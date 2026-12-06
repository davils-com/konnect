/*
 * Copyright 2026 Davils
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(DavilsInternal::class)

package com.davils.konnect.ipc.client

import com.davils.konnect.ipc.client.builder.IpcClientBuilder
import com.davils.konnect.ipc.client.fixture.ALICE_PROCESS
import com.davils.konnect.ipc.client.fixture.BrokenLogger
import com.davils.konnect.ipc.client.fixture.HELPER
import com.davils.konnect.ipc.client.fixture.RecordingLogger
import com.davils.konnect.ipc.client.fixture.ScriptedTransport
import com.davils.konnect.ipc.client.fixture.alicePeer
import com.davils.konnect.ipc.client.fixture.malloryPeer
import com.davils.konnect.ipc.client.transport.ConnectOutcome
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.log.FailureLogging
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.testing.ipc.ScriptedChannel
import com.davils.kontinuity.core.backoff.fixed
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration

private const val ATTEMPTED: String = "An IPC client tried to connect to its server"
private const val SERVER_REJECTED: String = "An IPC client left a server it does not trust"
private const val OUTCOME_KEY: String = "konnect.ipc.outcome"
private const val ATTEMPTS: Int = 5
private const val REJECTIONS: Int = 5
private const val BROKEN: String = "broken"
private const val FOURTH: Long = 4L
private const val RETRY_ATTEMPTS: Int = 2
private const val INTERVAL_FAILED: String = "An interval function failed and the backoff took its place"
private val throwers: List<() -> Throwable> = listOf(
    { IllegalStateException(BROKEN) },
    { CancellationException(BROKEN) },
)

private fun client(transport: ScriptedTransport, logger: Logger, attempts: Int = 1): IpcClient {
    val builder = IpcClientBuilder()
    builder.address = HELPER
    builder.telemetry = ipcTelemetry { logging { this.logger = logger } }
    builder.connectRetry {
        maxAttempts = attempts
        backoff = fixed(Duration.ZERO)
    }
    return IpcClient(builder.build(), transport)
}

private fun brokenIntervalClient(logger: Logger, failures: FailureLogging): IpcClient {
    val builder = IpcClientBuilder()
    builder.address = HELPER
    builder.telemetry = ipcTelemetry {
        logging {
            this.logger = logger
            this.failures = failures
        }
    }
    builder.connectRetry {
        maxAttempts = RETRY_ATTEMPTS
        backoff = fixed(Duration.ZERO)
        interval { _, _, _ -> error(BROKEN) }
    }
    return IpcClient(
        builder.build(),
        ScriptedTransport(connecting = { ConnectOutcome.Refused(IpcConnectResult.NotFound) }),
    )
}

private fun connectedTo(peer: IpcPeer): ScriptedTransport =
    ScriptedTransport(connecting = { ConnectOutcome.Connected(ScriptedChannel(peer = peer)) })

class IpcClientLoggingTest : FunSpec({
    context("an attempt") {
        test("that failed is written with its outcome at the level debug, at its first, second and fourth occurrence") {
            val logger = RecordingLogger()
            val transport = ScriptedTransport(connecting = { ConnectOutcome.Refused(IpcConnectResult.NotFound) })

            client(transport, logger, ATTEMPTS).connect() shouldBe IpcConnectResult.NotFound

            val records = logger.of(ATTEMPTED)
            records.map { record -> record.number("konnect.ipc.occurrences") } shouldBe listOf(1L, 2L, FOURTH)
            records.map { record -> record.text(OUTCOME_KEY) }.toSet() shouldBe setOf("not_found")
            records.map { record -> record.level }.toSet() shouldBe setOf(LogLevel.Debug)
            records.first().logger shouldBe "app.client"
            records.first().text("konnect.ipc.address") shouldBe "user:helper"
        }

        test("that failed is written with every outcome") {
            val logger = RecordingLogger()
            val writer = LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging)
            val failed = listOf(
                IpcConnectResult.NotFound,
                IpcConnectResult.AccessDenied,
                IpcConnectResult.TimedOut,
                IpcConnectResult.Unavailable("no server"),
                IpcConnectResult.Failed(IpcSystemError(code = null, description = "IOException")),
            )

            failed.forEach { result -> ClientLog(writer, HELPER).attempted(result) }

            logger.of(ATTEMPTED).map { record -> record.text(OUTCOME_KEY) } shouldBe listOf(
                "not_found",
                "access_denied",
                "timed_out",
                "unavailable",
                "failed",
            )
        }

        test("that connected is written with the server") {
            val logger = RecordingLogger()

            val result = client(connectedTo(alicePeer), logger).connect()

            result.shouldBeInstanceOf<IpcConnectResult.Connected>().connection.close()
            val record = logger.single(ATTEMPTED)
            record.text(OUTCOME_KEY) shouldBe "connected"
            record.text("konnect.ipc.peer.user") shouldBe "alice"
            record.number("konnect.ipc.peer.process_id") shouldBe ALICE_PROCESS
        }
    }

    context("a server the client does not trust") {
        test("is written as a warning at its first, second and fourth occurrence") {
            val logger = RecordingLogger()
            val client = client(connectedTo(malloryPeer), logger)

            repeat(REJECTIONS) { client.connect().shouldBeInstanceOf<IpcConnectResult.ServerRejected>() }

            val records = logger.of(SERVER_REJECTED)
            records.map { record -> record.number("konnect.ipc.occurrences") } shouldBe listOf(1L, 2L, FOURTH)
            records.first().level shouldBe LogLevel.Warn
            records.first().text("konnect.ipc.peer.user") shouldBe "mallory"
            logger.of(ATTEMPTED) shouldBe emptyList()
        }
    }

    context("a logger that throws") {
        test("changes no connect, even with a cancellation, and is counted") {
            throwers.forEach { failure ->
                val client = client(connectedTo(alicePeer), BrokenLogger(failure))

                val connected = client.connect().shouldBeInstanceOf<IpcConnectResult.Connected>()
                connected.connection.close()

                client.loggingFailures shouldBeGreaterThan 0L
                currentCoroutineContext().isActive shouldBe true
            }
        }
    }

    context("a logger that throws a failure of the platform on a connect") {
        test("closes the connection it would have handed out") {
            listOf<() -> Throwable>({ OutOfMemoryError(BROKEN) }, { StackOverflowError(BROKEN) }).forEach { fatal ->
                val channel = ScriptedChannel(peer = alicePeer)
                val transport = ScriptedTransport(connecting = { ConnectOutcome.Connected(channel) })
                val logger = RecordingLogger { record -> if (record.message == ATTEMPTED) throw fatal() }

                shouldThrow<VirtualMachineError> { client(transport, logger).connect() }

                channel.closes shouldBe 1
            }
        }
    }

    context("the retry of a connect") {
        test("logs under the child of the client with the failures the IPC logging shows") {
            listOf(FailureLogging.Type, FailureLogging.Full).forEach { failures ->
                val logger = RecordingLogger()

                brokenIntervalClient(logger, failures).connect() shouldBe IpcConnectResult.NotFound

                val record = logger.single(INTERVAL_FAILED)
                record.logger shouldBe "app.client.retry"
                record.text("kontinuity.instance") shouldBe "konnect.ipc.connect"
                (record.cause != null) shouldBe (failures == FailureLogging.Full)
            }
        }

        test("logs nothing without a logger") {
            val off = RecordingLogger(threshold = LogLevel.Off)

            brokenIntervalClient(off, FailureLogging.Full).connect() shouldBe IpcConnectResult.NotFound
            brokenIntervalClient(Logger.None, FailureLogging.Full).connect() shouldBe IpcConnectResult.NotFound

            off.records shouldBe emptyList()
        }
    }

    context("no logger") {
        test("writes nothing and counts no failure") {
            val off = RecordingLogger(threshold = LogLevel.Off)
            listOf(off, Logger.None).forEach { logger ->
                val client = client(connectedTo(malloryPeer), logger)

                client.connect()

                client.loggingFailures shouldBe 0L
            }
            off.records shouldBe emptyList()
        }
    }
})
