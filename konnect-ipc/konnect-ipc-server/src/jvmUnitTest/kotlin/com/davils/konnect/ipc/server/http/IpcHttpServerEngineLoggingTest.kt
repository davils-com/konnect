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

package com.davils.konnect.ipc.server.http

import com.davils.kollect.core.health.Health
import com.davils.kollect.core.health.HealthStatus
import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.core.transport.IpcChannelRead
import com.davils.konnect.ipc.server.fixture.BrokenLogger
import com.davils.konnect.ipc.server.fixture.RecordingLogger
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.http.engine.EngineLog
import com.davils.konnect.ipc.server.http.exchange.fixture.get
import com.davils.konnect.ipc.server.http.exchange.fixture.request
import com.davils.konnect.ipc.server.http.fixture.ScriptedEndpoint
import com.davils.konnect.ipc.server.http.fixture.served
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.testing.ipc.ScriptedChannel
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import com.davils.kore.kheck.record.LogValue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

private const val STARTED: String = "An HTTP engine over IPC started"
private const val BIND_FAILED: String = "An HTTP engine over IPC could not bind its IPC server and stopped"
private const val ACCEPT_FAILED: String = "An HTTP engine over IPC could not accept a connection and tries again"
private const val FORCED: String = "An HTTP engine over IPC cancelled the calls that outlived its grace period"
private const val STOPPED: String = "An HTTP engine over IPC stopped"
private const val LOST: String = "An HTTP engine over IPC lost a connection"
private const val REJECTED: String = "An HTTP engine over IPC rejected requests it could not serve"
private const val OCCURRENCES: String = "konnect.ipc.occurrences"
private const val HELLO: String = "/hello"
private const val LOSSES: Int = 5
private const val FOURTH: Long = 4L
private const val ECHO: String = "/echo"
private const val BODY_TIMEOUT: Int = 100
private const val FAILURES: Int = 5
private const val REJECTIONS: Int = 3
private const val POLL: Int = 5
private const val GRACE: Long = 20L
private const val BUFFER: Int = 1024
private const val BROKEN: String = "broken"
private val throwers: List<() -> Throwable> = listOf(
    { IllegalStateException(BROKEN) },
    { CancellationException(BROKEN) },
)

private fun endpointOf(logger: Logger, bindResult: IpcBindResult = IpcBindResult.Bound): ScriptedEndpoint =
    ScriptedEndpoint(bindResult = bindResult, telemetry = ipcTelemetry { logging { this.logger = logger } })

private suspend fun startedAndStopped() {
    val states = CopyOnWriteArrayList<String>()
    var engine: IpcHttpServerEngine? = null
    val logger = RecordingLogger { record ->
        if (record.message == STOPPED) states.add(engine?.toString().orEmpty())
    }
    val endpoint = endpointOf(logger)

    served(endpoint = endpoint) { running ->
        engine = running.engine
        running.engine.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 0)
    }

    logger.messages shouldBe listOf(STARTED, STOPPED)
    logger.single(STARTED).level shouldBe LogLevel.Info
    logger.single(STARTED).logger shouldBe "app.http"
    logger.single(STOPPED).text("konnect.ipc.address") shouldBe "user:konnect-service"
    states.single() shouldBe "IpcHttpServerEngine(user:konnect-service, Stopped)"
    endpoint.reports shouldBe 1
}

class IpcHttpServerEngineLoggingTest : FunSpec({
    context("starting and stopping") {
        test("write the start and, once the engine stopped and its server was closed, the stop") {
            startedAndStopped()
        }

        test("leave the report of a server that was closed before to its closer") {
            val logger = RecordingLogger()
            val endpoint = endpointOf(logger)

            served(endpoint = endpoint) { running ->
                endpoint.shut()
                running.engine.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 0)
            }

            logger.messages shouldBe listOf(STARTED, STOPPED)
            endpoint.reports shouldBe 0
        }

        test("write the calls cancelled after the grace period once the engine stopped") {
            val entered = CompletableDeferred<Unit>()
            val logger = RecordingLogger()
            served(endpoint = endpointOf(logger), routes = {
                get(HELLO) {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }) { running ->
                running.connect().send(get(HELLO))
                entered.await()

                running.engine.stopSuspend(gracePeriodMillis = GRACE, timeoutMillis = 1_000)
            }

            logger.messages shouldBe listOf(STARTED, FORCED, STOPPED)
            val record = logger.single(FORCED)
            record.level shouldBe LogLevel.Warn
            record.fields["konnect.ipc.http.grace_period"] shouldBe LogValue.Elapsed(GRACE.milliseconds)
        }

        test("write a bind that failed as an error") {
            val logger = RecordingLogger()

            shouldThrow<IpcHttpServerBindException> {
                served(endpoint = endpointOf(logger, IpcBindResult.AccessDenied)) {}
            }

            val record = logger.single(BIND_FAILED)
            record.level shouldBe LogLevel.Error
            record.text("konnect.ipc.outcome") shouldBe "access_denied"
            logger.messages shouldBe listOf(BIND_FAILED)
        }
    }

    context("accepting") {
        test("writes failed accepts as a warning at their first, second and fourth occurrence") {
            val logger = RecordingLogger()
            served(endpoint = endpointOf(logger)) { running ->
                repeat(FAILURES) {
                    running.endpoint.offer(IpcAcceptResult.Failed(IpcSystemError(code = null, description = "x")))
                }
                while (running.engine.check() == Health.Up) delay(POLL.milliseconds)
            }

            val records = logger.of(ACCEPT_FAILED)
            records.map { record -> record.number(OCCURRENCES) } shouldBe listOf(1L, 2L, FOURTH)
            records.first().level shouldBe LogLevel.Warn
        }
    }

    context("serving") {
        test("writes a connection lost to its transport at the level debug") {
            val logger = RecordingLogger()
            served(endpoint = endpointOf(logger)) { running ->
                val channel = ScriptedChannel(
                    reads = listOf(IpcChannelRead.Failed(IpcSystemError(code = 5, description = "broken"))),
                )
                running.endpoint.offer(IpcAcceptResult.Accepted(IpcConnection(channel, bufferSize = BUFFER)))
                while (logger.of(LOST).isEmpty()) delay(POLL.milliseconds)
            }

            logger.single(LOST).level shouldBe LogLevel.Debug
        }

        test("writes lost connections at their first, second and fourth occurrence") {
            val logger = RecordingLogger()
            val log = EngineLog(LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging), SERVICE)

            repeat(LOSSES) { log.lost() }

            logger.of(LOST).map { record -> record.number(OCCURRENCES) } shouldBe listOf(1L, 2L, FOURTH)
        }

        test("writes rejected requests at their first and second occurrence only") {
            val logger = RecordingLogger()
            served(endpoint = endpointOf(logger)) { running ->
                repeat(REJECTIONS) {
                    val broken = running.connect()
                    broken.exchange("BROKEN\r\n\r\n")
                    broken.rest()
                }
            }

            val records = logger.of(REJECTED)
            records.map { record -> record.number(OCCURRENCES) } shouldBe listOf(1L, 2L)
            records.first().level shouldBe LogLevel.Info
            records.first().text("konnect.ipc.http.rejection") shouldBe "malformed"
        }

        test("writes a body that did not arrive in time as a rejection") {
            val logger = RecordingLogger()
            served(
                endpoint = endpointOf(logger),
                configure = { requestBodyTimeout = BODY_TIMEOUT.milliseconds },
                routes = { post(ECHO) { call.respondText(call.receiveText()) } },
            ) { running ->
                val client = running.connect()
                client.send(request("POST $ECHO HTTP/1.1", "Content-Length: 10", body = "slow"))
                client.rest()
            }

            val record = logger.single(REJECTED)
            record.level shouldBe LogLevel.Info
            record.text("konnect.ipc.http.rejection") shouldBe "body_timeout"
        }

        test("writes nothing per request") {
            val logger = RecordingLogger()
            served(endpoint = endpointOf(logger), routes = { get(HELLO) { call.respondText("hi") } }) { running ->
                val client = running.connect()
                repeat(REJECTIONS) { client.exchange(get(HELLO)) }
                running.engine.stopSuspend(gracePeriodMillis = 5_000, timeoutMillis = 6_000)
            }

            logger.messages shouldBe listOf(STARTED, STOPPED)
        }
    }

    context("a logger that throws") {
        test("changes nothing the engine does, even with a cancellation, and is counted") {
            throwers.forEach { failure ->
                val endpoint = endpointOf(BrokenLogger(failure))
                val failures = served(
                    endpoint = endpoint,
                    routes = { get(HELLO) { call.respondText("hi") } },
                ) { running ->
                    running.connect().exchange(get(HELLO)).body shouldBe "hi"
                    running.engine.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 0)
                    running.engine.check().status shouldBe HealthStatus.Down
                    running.engine.loggingFailures
                }

                failures shouldBeGreaterThan 0L
                endpoint.reports shouldBe 1
            }
        }
    }

    context("no logger") {
        test("writes nothing and counts no failure") {
            served(routes = { get(HELLO) { call.respondText("hi") } }) { running ->
                running.connect().exchange(get(HELLO))
                running.engine.stopSuspend(gracePeriodMillis = 0, timeoutMillis = 0)

                running.engine.loggingFailures shouldBe 0L
            }
        }
    }
})
