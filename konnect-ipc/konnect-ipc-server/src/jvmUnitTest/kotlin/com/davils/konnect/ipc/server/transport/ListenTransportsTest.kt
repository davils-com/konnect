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

package com.davils.konnect.ipc.server.transport

import com.davils.knot.platform.Host
import com.davils.knot.platform.HostSystem
import com.davils.konnect.ipc.core.access.IpcAccess
import com.davils.konnect.ipc.server.fixture.HELPER
import com.davils.konnect.ipc.server.fixture.RecordingListenLog
import com.davils.konnect.ipc.server.fixture.refusal
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.unix.UnixListenTransport
import com.davils.konnect.ipc.server.transport.windows.NamedPipeListenTransport
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.StandardTestDispatcher

private const val BUFFER: Int = 1024

class ListenTransportsTest : FunSpec({
    context("the transport of a platform") {
        test("is a named pipe on windows") {
            val transport = ListenTransports.forPlatform(HostSystem.Windows, StandardTestDispatcher())

            transport.shouldBeInstanceOf<NamedPipeListenTransport>()
        }

        test("is a unix domain socket on linux, macos and freebsd") {
            listOf(HostSystem.Linux, HostSystem.MacOs, HostSystem.FreeBsd).forEach { system ->
                val transport = ListenTransports.forPlatform(system, StandardTestDispatcher())

                transport.shouldBeInstanceOf<UnixListenTransport>()
            }
        }

        test("is unsupported where the platform offers no unix domain sockets") {
            val transport = ListenTransports.forPlatform(
                system = HostSystem.Linux,
                dispatcher = StandardTestDispatcher(),
                unixSockets = null,
            )

            transport shouldBe UnsupportedListenTransport
        }

        test("of the running platform is the one of its operating system") {
            val current = ListenTransports.forCurrentPlatform(StandardTestDispatcher())
            val expected = ListenTransports.forPlatform(Host.current.system, StandardTestDispatcher())

            current::class shouldBe expected::class
        }
    }

    context("an unknown or unsupported platform") {
        test("offers no local connections") {
            listOf(HostSystem.Unknown, HostSystem.Android, HostSystem.Ios, HostSystem.ChromeOs).forEach { system ->
                val transport = ListenTransports.forPlatform(system = system, dispatcher = StandardTestDispatcher())

                val listened = transport.listen(
                    address = HELPER,
                    access = IpcAccess.CURRENT_USER,
                    bufferSize = BUFFER,
                    log = RecordingListenLog(),
                )

                transport shouldBe UnsupportedListenTransport
                transport.currentUser.shouldBeNull()
                listened.refusal().shouldBeInstanceOf<IpcBindResult.Unavailable>()
            }
        }
    }
})
