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
import com.davils.konnect.ipc.core.access.IpcAccess
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.fixture.HELPER
import com.davils.konnect.ipc.server.fixture.HELPER_SOCKET
import com.davils.konnect.ipc.server.fixture.RecordingListenLog
import com.davils.konnect.ipc.server.fixture.immediate
import com.davils.konnect.ipc.server.fixture.refusal
import com.davils.konnect.ipc.server.fixture.withThreads
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.ListenOutcome
import com.davils.konnect.testing.ipc.FakeIpcEnvironment
import com.davils.konnect.testing.ipc.FakeUnixSocketApi
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async

private const val BUFFER: Int = 1024
private val pipe = IpcAddress.WindowsPipe("discord-ipc-0")

private fun transportOf(
    api: UnixSocketApi,
    user: String = FakeIpcEnvironment.USER,
    dispatcher: CoroutineDispatcher = immediate(),
): UnixListenTransport = UnixListenTransport(
    api = api,
    environment = FakeIpcEnvironment(userName = user),
    isMacOs = false,
    dispatcher = dispatcher,
)

class UnixListenTransportTest : FunSpec({
    context("the current user") {
        test("is the user the process runs as") {
            transportOf(FakeUnixSocketApi()).currentUser shouldBe IpcUser.UnixUser("alice")
        }

        test("is unknown when the name of the user is no valid name") {
            transportOf(FakeUnixSocketApi(), user = "").currentUser.shouldBeNull()
        }
    }

    context("listening") {
        test("binds a named address") {
            val transport = transportOf(FakeUnixSocketApi())

            val listened = transport.listen(
                address = HELPER,
                access = IpcAccess.CURRENT_USER,
                bufferSize = BUFFER,
                log = RecordingListenLog(),
            )

            listened.shouldBeInstanceOf<ListenOutcome.Listening>()
        }

        test("releases what it bound when the caller gave up before it learned of it") {
            val api = FakeUnixSocketApi()
            withThreads { dispatcher ->
                val caller = Job()
                val late = object : UnixSocketApi by api {
                    override fun move(source: FilePath, target: FilePath) {
                        api.move(source, target)
                        caller.cancel()
                    }
                }
                val binding = CoroutineScope(dispatcher + caller).async {
                    transportOf(late, dispatcher = dispatcher).listen(
                        address = HELPER,
                        access = IpcAccess.CURRENT_USER,
                        bufferSize = BUFFER,
                        log = RecordingListenLog(),
                    )
                }
                binding.join()
                binding.isCancelled shouldBe true
            }

            api.server.closes shouldBe 1
            api.locked shouldBe emptySet()
            api.exists(HELPER_SOCKET) shouldBe false
        }

        test("has nothing to release when it was refused once the caller had given up") {
            val api = FakeUnixSocketApi()
            withThreads { dispatcher ->
                val caller = Job()
                val taken = object : UnixSocketApi by api {
                    override fun lock(path: FilePath): AutoCloseable? {
                        caller.cancel()
                        return null
                    }
                }
                val binding = CoroutineScope(dispatcher + caller).async {
                    transportOf(taken, dispatcher = dispatcher).listen(
                        address = HELPER,
                        access = IpcAccess.CURRENT_USER,
                        bufferSize = BUFFER,
                        log = RecordingListenLog(),
                    )
                }
                binding.join()
                binding.isCancelled shouldBe true
            }

            api.server.closes shouldBe 0
        }

        test("cannot reach a windows pipe") {
            val transport = transportOf(FakeUnixSocketApi())
            val outcome = transport.listen(
                address = pipe,
                access = IpcAccess.CURRENT_USER,
                bufferSize = BUFFER,
                log = RecordingListenLog(),
            )

            outcome.refusal().shouldBeInstanceOf<IpcBindResult.Unavailable>()
        }
    }
})
