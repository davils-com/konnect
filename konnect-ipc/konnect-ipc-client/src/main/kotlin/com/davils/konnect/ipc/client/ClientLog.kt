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

import com.davils.kheck.api.LogLevel
import com.davils.kheck.api.Logger
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.log.Occurrences
import com.davils.konnect.ipc.core.log.bounded
import com.davils.konnect.ipc.core.log.peer
import com.davils.kore.core.annotation.DavilsInternal

private const val CHILD: String = "client"
private const val ATTEMPTED: String = "An IPC client tried to connect to its server"
private const val SERVER_REJECTED: String = "An IPC client left a server it does not trust"
private const val ADDRESS_KEY: String = "konnect.ipc.address"
private const val OUTCOME_KEY: String = "konnect.ipc.outcome"
private const val OCCURRENCES_KEY: String = "konnect.ipc.occurrences"

internal class ClientLog(private val writer: LogWriter, address: IpcAddress) {
    private val logger: Logger = writer.child(CHILD)

    private val where: String = bounded(address.toString())

    private val rejections: Occurrences = Occurrences()

    private val failures: Occurrences = Occurrences()

    fun attempted(result: IpcConnectResult) {
        when (result) {
            is IpcConnectResult.ServerRejected -> rejected(result.peer)

            is IpcConnectResult.Connected -> connected(result.connection.peer)

            IpcConnectResult.NotFound,
            IpcConnectResult.AccessDenied,
            IpcConnectResult.TimedOut,
            is IpcConnectResult.Unavailable,
            is IpcConnectResult.Failed,
            -> failed(result)
        }
    }

    private fun connected(peer: IpcPeer) {
        writer.write(logger, LogLevel.Debug) {
            field(name = ADDRESS_KEY, value = where)
            field(name = OUTCOME_KEY, value = CONNECTED)
            peer(peer)
            ATTEMPTED
        }
    }

    private fun failed(result: IpcConnectResult) {
        val occurrences = failures.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Debug) {
            field(name = ADDRESS_KEY, value = where)
            field(name = OUTCOME_KEY, value = result.outcome)
            field(name = OCCURRENCES_KEY, value = occurrences)
            ATTEMPTED
        }
    }

    private fun rejected(peer: IpcPeer) {
        val occurrences = rejections.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Warn) {
            field(name = ADDRESS_KEY, value = where)
            peer(peer)
            field(name = OCCURRENCES_KEY, value = occurrences)
            SERVER_REJECTED
        }
    }
}
