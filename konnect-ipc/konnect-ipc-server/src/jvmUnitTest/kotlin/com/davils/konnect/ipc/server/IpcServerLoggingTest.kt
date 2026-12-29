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

package com.davils.konnect.ipc.server

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.PathStyle
import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.log.FailureLogging
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.server.builder.IpcServerBuilder
import com.davils.konnect.ipc.server.fixture.ALICE_PROCESS
import com.davils.konnect.ipc.server.fixture.BrokenLogger
import com.davils.konnect.ipc.server.fixture.ClosingListener
import com.davils.konnect.ipc.server.fixture.HELPER
import com.davils.konnect.ipc.server.fixture.LoggedRecord
import com.davils.konnect.ipc.server.fixture.RecordingLogger
import com.davils.konnect.ipc.server.fixture.ScriptedListener
import com.davils.konnect.ipc.server.fixture.ScriptedTransport
import com.davils.konnect.ipc.server.fixture.alicePeer
import com.davils.konnect.ipc.server.fixture.malloryPeer
import com.davils.konnect.ipc.server.fixture.withThreads
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.AcceptOutcome
import com.davils.konnect.ipc.server.transport.ListenLog
import com.davils.konnect.ipc.server.transport.ListenOutcome
import com.davils.konnect.testing.ipc.ScriptedChannel
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import com.davils.kore.kheck.record.LogValue
import com.davils.kore.testing.HostileFragments
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

private const val BOUND: String = "An IPC server listens on its address"
private const val REFUSED: String = "An IPC server could not bind its address"
private const val CLOSED: String = "An IPC server was closed"
private const val PEER_REJECTED: String = "An IPC server refused a peer that may not connect"
private const val ACCEPTED: String = "An IPC server accepted a peer"
private const val DISCONNECTED: String = "A connection of an IPC server was closed"
private const val WAITING: String = "An IPC server waits because every connection it may keep open is taken"
private const val STALE: String = "An IPC server deleted a socket left behind by a server that is gone"
private const val CLOSE_FAILED: String = "An IPC server could not release a part of its socket"
private const val ADDRESS_KEY: String = "konnect.ipc.address"
private const val OUTCOME_KEY: String = "konnect.ipc.outcome"
private const val PATH_KEY: String = "konnect.ipc.path"
private const val USER_KEY: String = "konnect.ipc.peer.user"
private const val OCCURRENCES_KEY: String = "konnect.ipc.occurrences"
private const val ADDRESS: String = "user:helper"
private const val BROKEN: String = "broken"
private const val REJECTIONS: Int = 9
private const val WAITS: Int = 5
private const val CUT: String = "[cut]"
private const val NAME_LENGTH: Int = 100
private const val NO_ROOM: String = "no room"
private const val IO_FAILURE: String = "IOException"
private const val ERROR_CODE: Long = 13L
private const val FOURTH: Long = 4L
private const val EIGHTH: Long = 8L
private val stale: FilePath = FilePath.parse("/run/konnect/helper.sock", PathStyle.Posix)
private val throwers: List<() -> Throwable> = listOf(
    { IllegalStateException(BROKEN) },
    { CancellationException(BROKEN) },
)

private fun server(
    transport: ScriptedTransport,
    logger: Logger,
    failures: FailureLogging = FailureLogging.Type,
    timeSource: TimeSource = TimeSource.Monotonic,
    block: IpcServerBuilder.() -> Unit = {},
): IpcServer {
    val builder = IpcServerBuilder()
    builder.address = HELPER
    builder.telemetry = ipcTelemetry {
        logging {
            this.logger = logger
            this.failures = failures
        }
    }
    builder.block()
    return IpcServer(builder.build(), transport, timeSource)
}

private fun accepting(vararg peers: IpcPeer): ScriptedTransport = acceptingAll(peers.toList())

private fun acceptingAll(peers: List<IpcPeer>): ScriptedTransport {
    val outcomes = peers.map { peer -> AcceptOutcome.Accepted(ScriptedChannel(peer)) }
    return ScriptedTransport(listening = { ListenOutcome.Listening(ScriptedListener(outcomes)) })
}

private fun refusing(result: IpcBindResult): ScriptedTransport =
    ScriptedTransport(listening = { ListenOutcome.Refused(result) })

private fun reporting(report: (ListenLog) -> Unit): ScriptedTransport = ScriptedTransport(
    listening = { log ->
        report(log)
        ListenOutcome.Listening(ClosingListener(log))
    },
)

private fun bindFrom(threads: ExecutorCoroutineDispatcher, server: IpcServer): IpcBindResult? = runBlocking(threads) {
    withTimeoutOrNull(2.seconds) { server.bind() }
}

private suspend fun bindsWhileTheBindIsWritten(threads: ExecutorCoroutineDispatcher): List<IpcBindResult?> {
    val seen = CopyOnWriteArrayList<IpcBindResult?>()
    var server: IpcServer? = null
    val logger = RecordingLogger { record ->
        val isOfBind = record.message == BOUND || record.message == STALE
        if (isOfBind) seen.add(server?.let { current -> bindFrom(threads, current) })
    }
    server = server(reporting { log -> log.staleSocketDeleted(stale) }, logger)

    server.bind() shouldBe IpcBindResult.Bound
    return seen
}

private suspend fun closedWhileItBinds(threads: ExecutorCoroutineDispatcher) {
    val seen = CopyOnWriteArrayList<IpcBindResult?>()
    var server: IpcServer? = null
    val logger = RecordingLogger { record ->
        if (record.message == CLOSE_FAILED) seen.add(server?.let { current -> bindFrom(threads, current) })
    }
    server = server(
        ScriptedTransport(
            listening = { log ->
                server?.close()
                ListenOutcome.Listening(ClosingListener(log))
            },
        ),
        logger,
    )

    server.bind() shouldBe IpcBindResult.Closed

    seen shouldBe listOf(IpcBindResult.Closed)
    logger.messages shouldBe listOf(CLOSED, CLOSE_FAILED)
}

private suspend fun statesWhileTheCloseIsWritten(): List<IpcServerState> {
    val states = CopyOnWriteArrayList<IpcServerState>()
    var server: IpcServer? = null
    val logger = RecordingLogger { record ->
        if (record.message == CLOSED) server?.let { current -> states.add(current.state.value) }
    }
    server = server(accepting(), logger)
    server.bind()

    server.close()
    server.close()

    logger.of(CLOSED).size shouldBe 1
    return states
}

private fun failingOnFirstAccepted(fatal: () -> Throwable): RecordingLogger {
    var isFirst = true
    return RecordingLogger { record ->
        if (record.message == ACCEPTED && isFirst) {
            isFirst = false
            throw fatal()
        }
    }
}

private suspend fun closedByItsLoggerOnAccept() {
    var server: IpcServer? = null
    val logger = RecordingLogger { record -> if (record.message == ACCEPTED) server?.close() }
    server = server(accepting(alicePeer), logger)
    server.bind()

    server.accept()

    server.state.value shouldBe IpcServerState.Closed
    logger.messages shouldBe listOf(BOUND, ACCEPTED)
    server.loggingFailures shouldBe 1L
}

class IpcServerLoggingTest : FunSpec({
    context("binding") {
        test("writes that the server listens, once") {
            val logger = RecordingLogger()
            val server = server(accepting(), logger)

            server.bind()
            server.bind()

            val record = logger.single(BOUND)
            record.level shouldBe LogLevel.Info
            record.logger shouldBe "app.server"
            record.text(ADDRESS_KEY) shouldBe ADDRESS
            logger.messages shouldBe listOf(BOUND)
        }

        test("writes every refusal with its outcome") {
            val refusals = listOf(
                IpcBindResult.AddressInUse to "address_in_use",
                IpcBindResult.AccessDenied to "access_denied",
                IpcBindResult.Unavailable(NO_ROOM) to "unavailable",
                IpcBindResult.Failed(IpcSystemError(code = ERROR_CODE, description = IO_FAILURE)) to "failed",
            )
            refusals.forEach { [result, label] ->
                val logger = RecordingLogger()

                server(refusing(result), logger).bind() shouldBe result

                val record = logger.single(REFUSED)
                record.level shouldBe LogLevel.Warn
                record.text(OUTCOME_KEY) shouldBe label
            }
        }

        test("writes the reason of an unavailable address and the error of a failure") {
            val logger = RecordingLogger()

            server(refusing(IpcBindResult.Unavailable(NO_ROOM)), logger).bind()
            listOf(ERROR_CODE, null).forEach { code ->
                val failed = IpcBindResult.Failed(IpcSystemError(code = code, description = IO_FAILURE))
                server(refusing(failed), logger).bind()
            }

            val [unavailable, failed, uncoded] = logger.of(REFUSED)
            unavailable.text("konnect.ipc.reason") shouldBe NO_ROOM
            failed.text("error.type") shouldBe IO_FAILURE
            failed.number("konnect.ipc.error_code") shouldBe ERROR_CODE
            uncoded.fields["konnect.ipc.error_code"].shouldBeNull()
        }

        test("of a closed server writes nothing but the close") {
            val logger = RecordingLogger()
            val server = server(accepting(), logger)
            server.close()

            server.bind() shouldBe IpcBindResult.Closed

            logger.messages shouldBe listOf(CLOSED)
        }

        test("writes a socket left behind as it was deleted, with its path") {
            val logger = RecordingLogger()

            server(reporting { log -> log.staleSocketDeleted(stale) }, logger).bind()

            logger.messages shouldBe listOf(STALE, BOUND)
            val record = logger.single(STALE)
            record.level shouldBe LogLevel.Info
            record.text(PATH_KEY) shouldBe stale.toString()
        }
    }

    context("the lock of the server") {
        test("is released before a record of the bind is written") {
            val seen = withThreads { threads -> bindsWhileTheBindIsWritten(threads) }

            seen shouldBe listOf(IpcBindResult.AlreadyBound, IpcBindResult.AlreadyBound)
        }

        test("is released before a part the listener could not release is written") {
            withThreads { threads -> closedWhileItBinds(threads) }
        }
    }

    context("closing") {
        test("writes the close once, after the server stopped listening") {
            statesWhileTheCloseIsWritten() shouldBe listOf(IpcServerState.Closed)
        }

        test("writes every part of the socket it could not release, by its type unless asked for more") {
            val typed = RecordingLogger()
            val full = RecordingLogger()

            listOf(typed to FailureLogging.Type, full to FailureLogging.Full).forEach { [logger, failures] ->
                val server = server(reporting {}, logger, failures)
                server.bind()
                server.close()
            }

            val record = typed.single(CLOSE_FAILED)
            record.level shouldBe LogLevel.Warn
            record.text("konnect.ipc.close_step") shouldBe "socket_path"
            record.text("error.type") shouldBe IO_FAILURE
            record.cause.shouldBeNull()
            full.single(CLOSE_FAILED).cause?.message shouldBe BROKEN
            typed.messages shouldBe listOf(BOUND, CLOSE_FAILED, CLOSED)
        }
    }

    context("accepting") {
        test("writes every accepted peer at the level trace") {
            val logger = RecordingLogger()
            val server = server(accepting(alicePeer), logger)
            server.bind()

            server.accept()

            val record = logger.single(ACCEPTED)
            record.level shouldBe LogLevel.Trace
            record.text(USER_KEY) shouldBe "alice"
            record.number("konnect.ipc.peer.process_id") shouldBe ALICE_PROCESS
        }

        test("writes a refused peer at its first, second, fourth and eighth occurrence") {
            val logger = RecordingLogger()
            val server = server(acceptingAll(List(REJECTIONS) { malloryPeer }), logger)
            server.bind()

            repeat(REJECTIONS) { server.accept() }

            val records = logger.of(PEER_REJECTED)
            records.map { record -> record.number(OCCURRENCES_KEY) } shouldBe listOf(1L, 2L, FOURTH, EIGHTH)
            records.map(LoggedRecord::level).toSet() shouldBe setOf(LogLevel.Warn)
            records.first().text(USER_KEY) shouldBe "mallory"
        }

        test("writes nothing for an accept that failed") {
            val logger = RecordingLogger()
            val failed = IpcAcceptResult.Failed(IpcSystemError(code = ERROR_CODE, description = IO_FAILURE))
            val listener = ScriptedListener(listOf(AcceptOutcome.Refused(failed)))
            val server = server(ScriptedTransport(listening = { ListenOutcome.Listening(listener) }), logger)
            server.bind()

            server.accept() shouldBe failed

            logger.messages shouldBe listOf(BOUND)
        }

        test("writes nothing for a server that does not listen") {
            val logger = RecordingLogger()

            server(accepting(), logger).accept() shouldBe IpcAcceptResult.NotListening

            logger.records shouldBe emptyList()
        }
    }

    context("a connection") {
        test("is written once when it is closed, after its slot is free, with the time it was open") {
            val time = TestTimeSource()
            val open = CopyOnWriteArrayList<Int>()
            val servers = CopyOnWriteArrayList<IpcServer>()
            val logger = RecordingLogger { record ->
                if (record.message == DISCONNECTED) open += servers.map(IpcServer::openConnections)
            }
            val server = server(accepting(alicePeer), logger, timeSource = time)
            servers += server
            server.bind()
            val connection = server.accept().shouldBeInstanceOf<IpcAcceptResult.Accepted>().connection

            time += 2.seconds
            connection.close()
            connection.close()

            val record = logger.single(DISCONNECTED)
            record.level shouldBe LogLevel.Debug
            record.text(USER_KEY) shouldBe "alice"
            record.fields["konnect.ipc.duration"] shouldBe LogValue.Elapsed(2.seconds)
            open shouldBe listOf(0)
        }

        test("that has to wait for a free one is written at its first, second and fourth occurrence") {
            val logger = RecordingLogger()
            val server = server(acceptingAll(List(WAITS + 1) { alicePeer }), logger) { maxConnections = 1 }
            server.bind()
            val first = server.accept().shouldBeInstanceOf<IpcAcceptResult.Accepted>().connection

            (1..WAITS).fold(first) { current, _ ->
                coroutineScope {
                    val waiting = async(start = CoroutineStart.UNDISPATCHED) { server.accept() }
                    waiting.isCompleted shouldBe false
                    current.close()
                    waiting.await().shouldBeInstanceOf<IpcAcceptResult.Accepted>().connection
                }
            }

            val records = logger.of(WAITING)
            records.map { record -> record.number(OCCURRENCES_KEY) } shouldBe listOf(1L, 2L, FOURTH)
            records.map(LoggedRecord::level).toSet() shouldBe setOf(LogLevel.Warn)
            records.first().number("konnect.ipc.limit") shouldBe 1L
        }

        test("that waits behind another accept while none is open writes no wait") {
            val logger = RecordingLogger()
            val server = server(accepting(), logger) { maxConnections = 1 }
            server.bind()

            coroutineScope {
                val accepts = List(2) { async(start = CoroutineStart.UNDISPATCHED) { server.accept() } }
                accepts.forEach { accept -> accept.cancelAndJoin() }
            }

            logger.of(WAITING) shouldBe emptyList()
        }

        test("that finds a free one writes no wait") {
            val logger = RecordingLogger()
            val server = server(accepting(alicePeer), logger) { maxConnections = 1 }
            server.bind()

            server.accept()

            logger.of(WAITING) shouldBe emptyList()
        }
    }

    context("a logger that throws") {
        test("changes nothing the server does, even with a cancellation, and is counted") {
            throwers.forEach { failure ->
                val server = server(accepting(alicePeer), BrokenLogger(failure))

                server.bind() shouldBe IpcBindResult.Bound
                server.accept().shouldBeInstanceOf<IpcAcceptResult.Accepted>()
                server.close()

                server.state.value shouldBe IpcServerState.Closed
                server.loggingFailures shouldBeGreaterThan 0L
                currentCoroutineContext().isActive shouldBe true
            }
        }
    }

    context("a logger that throws a failure of the platform on an accepted peer") {
        test("closes the connection, returns its slot and lets the server become idle") {
            listOf<() -> Throwable>({ OutOfMemoryError(BROKEN) }, { StackOverflowError(BROKEN) }).forEach { fatal ->
                val channels = listOf(ScriptedChannel(alicePeer), ScriptedChannel(alicePeer))
                val listener = ScriptedListener(channels.map { channel -> AcceptOutcome.Accepted(channel) })
                val logger = failingOnFirstAccepted(fatal)
                val transport = ScriptedTransport(listening = { ListenOutcome.Listening(listener) })
                val server = server(transport, logger) { maxConnections = 1 }
                server.bind()

                shouldThrow<VirtualMachineError> { server.accept() }

                channels.first().closes shouldBe 1
                val second = withTimeoutOrNull(2.seconds) { server.accept() }
                val accepted = second.shouldBeInstanceOf<IpcAcceptResult.Accepted>()
                accepted.connection.close()
                server.close()
                withTimeoutOrNull(2.seconds) { server.awaitIdle() } shouldBe Unit
            }
        }
    }

    context("a logger that closes the server while it writes") {
        test("is not called again for the close, which is counted") {
            closedByItsLoggerOnAccept()
        }
    }

    context("a logger that writes nothing") {
        test("is never asked to write and counts no failure") {
            val off = RecordingLogger(threshold = LogLevel.Off)
            listOf(off, Logger.None).forEach { logger ->
                val server = server(accepting(malloryPeer), logger)
                server.bind()
                server.accept()
                server.close()

                server.loggingFailures shouldBe 0L
            }

            off.records shouldBe emptyList()
        }

        test("keeps no record of the transport when there is no logger") {
            val server = server(reporting { log -> log.staleSocketDeleted(stale) }, Logger.None)

            server.bind() shouldBe IpcBindResult.Bound
            server.close()

            server.loggingFailures shouldBe 0L
            server.state.value shouldBe IpcServerState.Closed
        }
    }

    context("hostile and long text") {
        test("reaches only the values of fields") {
            val logger = RecordingLogger()
            val users = HostileFragments.all.filter(IpcUser.UnixUser::isValid)
            val peers = users.map { user -> IpcPeer(IpcUser.UnixUser(user), processId = null) }
            val server = server(acceptingAll(peers), logger)
            server.bind()

            repeat(peers.size) { server.accept() }

            logger.messages.toSet() shouldBe setOf(BOUND, PEER_REJECTED)
            val shown = logger.of(PEER_REJECTED).map { record -> record.text(USER_KEY) }
            users.containsAll(shown) shouldBe true
        }

        test("is cut to the longest logged text") {
            val logger = RecordingLogger()
            val names = List(Limits.MAX_LOGGED_TEXT_LENGTH / NAME_LENGTH + 1) { "p".repeat(NAME_LENGTH) }
            val text = names.joinToString(separator = "/", prefix = "/")
            val path = FilePath.parse(text, PathStyle.Posix)

            server(reporting { log -> log.staleSocketDeleted(path) }, logger).bind()

            val kept = text.take(Limits.MAX_LOGGED_TEXT_LENGTH - CUT.length)
            logger.single(STALE).text(PATH_KEY) shouldBe "$kept$CUT"
        }
    }
})
