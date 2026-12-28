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

package com.davils.konnect.ipc.server.transport.unix

import com.davils.katalog.files.FilePath
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.transport.unix.SocketClosedException
import com.davils.konnect.ipc.core.transport.unix.UnixServerSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.fixture.HELPER_DIRECTORY
import com.davils.konnect.ipc.server.fixture.HELPER_SOCKET
import com.davils.konnect.ipc.server.fixture.RecordingListenLog
import com.davils.konnect.ipc.server.fixture.immediate
import com.davils.konnect.ipc.server.fixture.withThreads
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.transport.AcceptOutcome
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.konnect.testing.ipc.FakeUnixServerSocket
import com.davils.konnect.testing.ipc.FakeUnixSocket
import com.davils.konnect.testing.ipc.FakeUnixSocketApi
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

private const val WAIT: Int = 50
private val staging: FilePath = HELPER_DIRECTORY.resolve(".konnect-0badc0de")
private val lockFile: FilePath = HELPER_DIRECTORY.resolve("helper.sock.lock")

private fun listenerOf(
    server: UnixServerSocket,
    api: FakeUnixSocketApi = FakeUnixSocketApi(),
    log: RecordingListenLog = RecordingListenLog(),
    lock: AutoCloseable = AutoCloseable {},
    dispatcher: CoroutineDispatcher = immediate(),
): UnixListener = UnixListener(
    server = server,
    path = HELPER_SOCKET,
    staging = staging,
    lock = lock,
    api = api,
    dispatcher = dispatcher,
    log = log,
)

class UnixListenerTest : FunSpec({
    context("accepting") {
        test("hands over the next socket and skips wakeups without one") {
            val listener = listenerOf(FakeUnixServerSocket(listOf(null, FakeUnixSocket())))

            listener.accept().shouldBeInstanceOf<AcceptOutcome.Accepted>()
        }

        test("reports a closed listener") {
            val server = FakeUnixServerSocket(failure = SocketClosedException("closed"))

            listenerOf(server).accept() shouldBe AcceptOutcome.Refused(IpcAcceptResult.NotListening)
        }

        test("reports any other problem without its message") {
            listenerOf(FakeUnixServerSocket(failure = IOException("broken"))).accept() shouldBe
                AcceptOutcome.Refused(IpcAcceptResult.Failed(IpcSystemError(code = null, description = "IOException")))
        }

        test("wakes the server when the caller gives up") {
            val server = FakeUnixServerSocket()

            withThreads { dispatcher ->
                val listener = UnixListener(
                    server = server,
                    path = HELPER_SOCKET,
                    staging = staging,
                    lock = AutoCloseable {},
                    api = FakeUnixSocketApi(),
                    dispatcher = dispatcher,
                    log = RecordingListenLog(),
                )
                withTimeoutOrNull(WAIT.milliseconds) { listener.accept() }
            }

            server.wakeups shouldBe 1
        }
    }

    context("accepts at the same time") {
        test("wait for their turn, so a cancelled one ends alone and leaves the client to the other") {
            val client = FakeUnixSocket()
            val server = LateServerSocket(client)
            withThreads { dispatcher ->
                val listener = listenerOf(server, dispatcher = dispatcher)
                coroutineScope {
                    val first = async(start = CoroutineStart.UNDISPATCHED) { listener.accept() }
                    server.entered.await()
                    val second = launch { listener.accept() }
                    yield()

                    second.cancelAndJoin()

                    server.wakeups.get() shouldBe 0
                    server.wakeup()
                    first.await().shouldBeInstanceOf<AcceptOutcome.Accepted>()
                }
            }
        }

        test("hand a client that arrived for a cancelled accept to the next one") {
            val client = FakeUnixSocket()
            val server = LateServerSocket(client)
            withThreads { dispatcher ->
                val listener = listenerOf(server, dispatcher = dispatcher)
                coroutineScope {
                    val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { listener.accept() }
                    server.entered.await()
                    cancelled.cancelAndJoin()

                    listener.accept().shouldBeInstanceOf<AcceptOutcome.Accepted>()
                }
            }

            client.closes shouldBe 0
        }

        test("close a client nobody accepted with the listener") {
            val client = FakeUnixSocket()
            val server = LateServerSocket(client)
            withThreads { dispatcher ->
                val listener = listenerOf(server, dispatcher = dispatcher)
                coroutineScope {
                    val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { listener.accept() }
                    server.entered.await()
                    cancelled.cancelAndJoin()
                }

                listener.close()

                listener.accept() shouldBe AcceptOutcome.Refused(IpcAcceptResult.NotListening)
            }

            client.closes shouldBe 1
        }
    }

    context("closing") {
        test("closes a client that arrived for a cancelled accept after the listener was closed") {
            val client = FakeUnixSocket()
            val arrived = CompletableDeferred<Unit>()
            withThreads { dispatcher ->
                val caller = Job()
                val closing = CompletableDeferred<UnixListener>()
                val server = object : UnixServerSocket by FakeUnixServerSocket() {
                    override fun accept(): UnixSocket {
                        caller.cancel()
                        runBlocking { closing.await() }.close()
                        arrived.complete(Unit)
                        return client
                    }
                }
                val listener = listenerOf(server, dispatcher = dispatcher)
                closing.complete(listener)

                val accepting = CoroutineScope(dispatcher + caller).async { listener.accept() }
                accepting.join()

                accepting.isCancelled shouldBe true
            }

            arrived.isCompleted shouldBe true
            client.closes shouldBe 1
        }

        test("closes the server once, removes its socket and staging directory, releases its lock, refuses to accept") {
            val server = FakeUnixServerSocket(listOf(FakeUnixSocket()))
            val api = FakeUnixSocketApi(existing = setOf(HELPER_SOCKET))
            val lock = api.lock(lockFile).shouldNotBeNull()
            val listener = listenerOf(server, api, lock = lock)

            listener.close()
            listener.close()

            server.closes shouldBe 1
            api.deleted shouldBe listOf(HELPER_SOCKET, staging)
            api.locked shouldBe emptySet()
            listener.accept() shouldBe AcceptOutcome.Refused(IpcAcceptResult.NotListening)
        }

        test("reports every part it could not release once it tried them all") {
            val fake = FakeUnixSocketApi(existing = setOf(HELPER_SOCKET))
            val api = object : UnixSocketApi by fake {
                override fun delete(path: FilePath) {
                    fake.delete(path)
                    throw IOException("busy")
                }
            }
            val log = RecordingListenLog()
            val listener = UnixListener(
                server = FakeUnixServerSocket(),
                path = HELPER_SOCKET,
                staging = staging,
                lock = AutoCloseable { throw IOException("busy") },
                api = api,
                dispatcher = immediate(),
                log = log,
            )

            listener.close()

            fake.deleted shouldBe listOf(HELPER_SOCKET, staging)
            log.closeFailures shouldBe listOf(
                CloseStep.ServerSocket,
                CloseStep.SocketPath,
                CloseStep.StagingDirectory,
                CloseStep.SocketLock,
            )
        }

        test("reports nothing when every part was released") {
            val log = RecordingListenLog()

            listenerOf(FakeUnixServerSocket(closeFailure = null), log = log).close()

            log.closeFailures shouldBe emptyList()
        }
    }
})
