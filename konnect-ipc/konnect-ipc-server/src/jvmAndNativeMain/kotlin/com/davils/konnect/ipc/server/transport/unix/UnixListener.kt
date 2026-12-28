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
import com.davils.konnect.ipc.core.transport.blocking
import com.davils.konnect.ipc.core.transport.toSystemError
import com.davils.konnect.ipc.core.transport.unix.SocketClosedException
import com.davils.konnect.ipc.core.transport.unix.UnixChannel
import com.davils.konnect.ipc.core.transport.unix.UnixServerSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.transport.AcceptOutcome
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.konnect.ipc.server.transport.IpcListener
import com.davils.konnect.ipc.server.transport.ListenLog
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

private const val NOT_LISTENING: String = "the listener is closed"

@OptIn(ExperimentalAtomicApi::class)
internal class UnixListener(
    private val server: UnixServerSocket,
    private val path: FilePath,
    private val staging: FilePath,
    private val lock: AutoCloseable,
    private val api: UnixSocketApi,
    private val dispatcher: CoroutineDispatcher,
    private val log: ListenLog,
) : IpcListener {
    private val open = AtomicBoolean(true)

    private val turn = Mutex()

    private val kept = AtomicReference<UnixSocket?>(null)

    override suspend fun accept(): AcceptOutcome = try {
        AcceptOutcome.Accepted(UnixChannel(turn.withLock { nextSocket() }, dispatcher))
    } catch (_: SocketClosedException) {
        AcceptOutcome.Refused(IpcAcceptResult.NotListening)
    } catch (expectedFailure: IOException) {
        AcceptOutcome.Refused(IpcAcceptResult.Failed(expectedFailure.toSystemError()))
    }

    override fun close() {
        if (!open.compareAndSet(expectedValue = true, newValue = false)) return
        val serverFailure = failureOf { server.close() }
        val pathFailure = failureOf { api.delete(path) }
        val stagingFailure = failureOf { api.delete(staging) }
        val lockFailure = failureOf { lock.close() }
        serverFailure.reportedTo(log, CloseStep.ServerSocket)
        pathFailure.reportedTo(log, CloseStep.SocketPath)
        stagingFailure.reportedTo(log, CloseStep.StagingDirectory)
        lockFailure.reportedTo(log, CloseStep.SocketLock)
        closeKept()
    }

    private suspend fun nextSocket(): UnixSocket {
        var socket = kept.exchange(null)
        while (socket == null) {
            if (!open.load()) throw SocketClosedException(NOT_LISTENING)
            socket = blocking(dispatcher, onCancel = server::wakeup, onDiscard = ::keep) { server.accept() }
        }
        return socket
    }

    private fun keep(socket: UnixSocket?) {
        kept.store(socket)
        if (!open.load()) closeKept()
    }

    private fun closeKept() {
        failureOf { kept.exchange(null)?.close() }.reportedTo(log, CloseStep.AcceptedSocket)
    }
}
