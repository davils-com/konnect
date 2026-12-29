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

@file:OptIn(ExperimentalForeignApi::class, DavilsInternal::class)

package com.davils.konnect.ipc.core.transport.unix

import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.posix.EAGAIN
import platform.posix.ECONNABORTED
import platform.posix.POLLIN
import platform.posix.close
import platform.posix.errno
import platform.posix.pollfd

private const val WATCHED: Int = 2
private const val DRAIN_BYTES: Int = 64
private val transient: Set<Int> = setOf(EAGAIN, ECONNABORTED)

@DavilsPlatformBinding
internal class PosixServerSocket(socket: Int, private val wakes: WakePipe) : UnixServerSocket {
    private val descriptor = SocketDescriptor(
        value = socket,
        abort = { _ -> wakes.wake() },
        release = { value -> released(value) },
    )

    override fun accept(): UnixSocket? = descriptor.use { socket -> acceptedFrom(socket) }

    private fun acceptedFrom(socket: Int): UnixSocket? {
        if (!isReadable(socket)) return null
        return connected(acceptedSocket(socket))
    }

    override fun wakeup() {
        try {
            descriptor.use { _ -> wakes.wake() }
        } catch (_: SocketClosedException) {
            return
        }
    }

    override fun close() {
        descriptor.close()
    }

    private fun isReadable(socket: Int): Boolean = memScoped {
        val watched = allocArray<pollfd>(WATCHED)
        watched[0].fd = socket
        watched[0].events = POLLIN.convert()
        watched[1].fd = wakes.readEnd
        watched[1].events = POLLIN.convert()
        val ready = PosixCalls.retried { polled(watched, WATCHED).toLong() }
        PosixCalls.checked(ready.toInt(), "poll")
        val isWoken = watched[1].revents.toInt() != 0
        if (isWoken) wakes.drain(DRAIN_BYTES)
        !isWoken && watched[0].revents.toInt() != 0
    }

    private fun connected(accepted: Int): UnixSocket? {
        if (accepted >= 0) return PosixSocket(accepted)
        if (errno in transient) return null
        PosixCalls.failed("accept")
    }

    private fun released(socket: Int) {
        val _ = close(socket)
        wakes.close()
    }
}
