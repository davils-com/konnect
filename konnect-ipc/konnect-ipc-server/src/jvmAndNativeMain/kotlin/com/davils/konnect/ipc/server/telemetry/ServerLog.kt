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

package com.davils.konnect.ipc.server.telemetry

import com.davils.katalog.files.FilePath
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.log.Occurrences
import com.davils.konnect.ipc.core.log.bounded
import com.davils.konnect.ipc.core.log.failure
import com.davils.konnect.ipc.core.log.peer
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import kotlinx.io.IOException
import kotlin.time.Duration

private const val CHILD: String = "server"
private const val BIND_REFUSED: String = "An IPC server could not bind its address"
private const val BOUND: String = "An IPC server listens on its address"
private const val CLOSED: String = "An IPC server was closed"
private const val PEER_REJECTED: String = "An IPC server refused a peer that may not connect"
private const val ACCEPTED: String = "An IPC server accepted a peer"
private const val DISCONNECTED: String = "A connection of an IPC server was closed"
private const val LIMIT_REACHED: String = "An IPC server waits because every connection it may keep open is taken"
private const val STALE_DELETED: String = "An IPC server deleted a socket left behind by a server that is gone"
private const val CLOSE_FAILED: String = "An IPC server could not release a part of its socket"
private val staleLevel: LogLevel = LogLevel.Info
private val closeFailedLevel: LogLevel = LogLevel.Warn

@OptIn(DavilsInternal::class)
internal class ServerLog(private val writer: LogWriter, address: IpcAddress) {
    private val logger: Logger = writer.child(CHILD)

    private val where: String = bounded(address.toString())

    private val rejections: Occurrences = Occurrences()

    private val waits: Occurrences = Occurrences()

    val isStaleSocketWritten: Boolean get() = writer.isEnabled(logger, staleLevel)

    val isCloseFailureWritten: Boolean get() = writer.isEnabled(logger, closeFailedLevel)

    fun bound(result: IpcBindResult) {
        when (result) {
            IpcBindResult.Bound -> listening()

            IpcBindResult.AlreadyBound,
            IpcBindResult.Closed,
            -> Unit

            IpcBindResult.AddressInUse,
            IpcBindResult.AccessDenied,
            is IpcBindResult.Unavailable,
            is IpcBindResult.Failed,
            -> refused(result)
        }
    }

    fun accepted(result: IpcAcceptResult) {
        when (result) {
            is IpcAcceptResult.Accepted -> admitted(result.connection.peer)

            is IpcAcceptResult.PeerRejected -> rejected(result.peer)

            IpcAcceptResult.NotListening,
            is IpcAcceptResult.Failed,
            -> Unit
        }
    }

    fun disconnected(peer: IpcPeer, openFor: Duration) {
        writer.write(logger, LogLevel.Debug) {
            address(where)
            peer(peer)
            duration(name = DURATION_KEY, value = openFor)
            DISCONNECTED
        }
    }

    fun limitReached(limit: Int) {
        val occurrences = waits.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Warn) {
            address(where)
            field(name = LIMIT_KEY, value = limit)
            field(name = OCCURRENCES_KEY, value = occurrences)
            LIMIT_REACHED
        }
    }

    fun closed() {
        writer.write(logger, LogLevel.Info) {
            address(where)
            CLOSED
        }
    }

    fun staleSocketDeleted(path: FilePath) {
        writer.write(logger, staleLevel) {
            address(where)
            field(name = PATH_KEY, value = bounded(path.toString()))
            STALE_DELETED
        }
    }

    fun closeFailed(step: CloseStep, cause: IOException) {
        writer.write(logger, closeFailedLevel) {
            address(where)
            field(name = CLOSE_STEP_KEY, value = step.label)
            failure(cause, writer.settings)
            CLOSE_FAILED
        }
    }

    private fun listening() {
        writer.write(logger, LogLevel.Info) {
            address(where)
            BOUND
        }
    }

    private fun refused(result: IpcBindResult) {
        writer.write(logger, LogLevel.Warn) {
            address(where)
            refusal(result)
            BIND_REFUSED
        }
    }

    private fun admitted(peer: IpcPeer) {
        writer.write(logger, LogLevel.Trace) {
            address(where)
            peer(peer)
            ACCEPTED
        }
    }

    private fun rejected(peer: IpcPeer) {
        val occurrences = rejections.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Warn) {
            address(where)
            peer(peer)
            field(name = OCCURRENCES_KEY, value = occurrences)
            PEER_REJECTED
        }
    }
}
