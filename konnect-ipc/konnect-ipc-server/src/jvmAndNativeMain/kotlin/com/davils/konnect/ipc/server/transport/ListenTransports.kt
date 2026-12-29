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
import com.davils.konnect.ipc.core.IpcPlatform
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.transport.unix.UnixListenTransport
import com.davils.konnect.ipc.server.transport.windows.NamedPipeListenTransport
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.coroutines.CoroutineDispatcher

internal object ListenTransports {
    fun forCurrentPlatform(dispatcher: CoroutineDispatcher): ListenTransport =
        forPlatform(Host.current.system, dispatcher)

    fun forPlatform(
        system: HostSystem,
        dispatcher: CoroutineDispatcher,
        unixSockets: UnixSocketApi? = IpcPlatform.unixSockets,
    ): ListenTransport = when (system) {
        HostSystem.Windows -> {
            NamedPipeListenTransport(
                library = { IpcPlatform.namedPipes },
                dispatcher = dispatcher,
                currentProcessId = IpcPlatform.currentProcessId,
            )
        }

        HostSystem.Linux,
        HostSystem.MacOs,
        HostSystem.FreeBsd,
        -> {
            unixTransport(api = unixSockets, isMacOs = system == HostSystem.MacOs, dispatcher = dispatcher)
        }

        HostSystem.Android,
        HostSystem.Ios,
        HostSystem.ChromeOs,
        HostSystem.Unknown,
        -> {
            UnsupportedListenTransport
        }
    }

    private fun unixTransport(api: UnixSocketApi?, isMacOs: Boolean, dispatcher: CoroutineDispatcher): ListenTransport {
        if (api == null) return UnsupportedListenTransport
        return UnixListenTransport(
            api = api,
            environment = IpcPlatform.environment,
            isMacOs = isMacOs,
            dispatcher = dispatcher,
        )
    }
}
