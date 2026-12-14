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
import kotlinx.io.IOException
import platform.posix.EAGAIN
import platform.posix.ECONNABORTED
import platform.posix.POLLIN
import platform.posix.accept
import platform.posix.close
import platform.posix.errno
import platform.posix.poll
import platform.posix.pollfd

private const val WAIT_FOREVER: Int = -1
private const val DRAIN_BYTES: Int = 64
private val transient: Set<Int> = setOf(EAGAIN, ECONNABORTED)

@DavilsPlatformBinding
internal class MacosServerSocket(socket: Int, private val wakes: WakePipe) : UnixServerSocket {
    private val descriptor = SocketDescriptor(
        value = socket,
        abort = { _ -> wakes.wake() },
        release = { value -> released(value) },
    )

    override fun accept(): UnixSocket? = descriptor.use { socket -> acceptedFrom(socket) }

    private fun acceptedFrom(socket: Int): UnixSocket? {
        if (!isReadable(socket)) return null
        val accepted = MacosCalls.retried { accept(socket, null, null).toLong() }
        return connected(accepted.toInt())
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
        val watched = allocArray<pollfd>(2)
        watched[0].fd = socket
        watched[0].events = POLLIN.convert()
        watched[1].fd = wakes.readEnd
        watched[1].events = POLLIN.convert()
        MacosCalls.retried { poll(watched, 2.convert(), WAIT_FOREVER).toLong() }.let { ready ->
            MacosCalls.checked(ready.toInt(), "poll")
        }
        val isWoken = watched[1].revents.toInt() != 0
        if (isWoken) wakes.drain(DRAIN_BYTES)
        !isWoken && watched[0].revents.toInt() != 0
    }

    private fun connected(accepted: Int): UnixSocket? {
        if (accepted >= 0) return prepared(accepted)
        if (errno in transient) return null
        MacosCalls.failed("accept")
    }

    private fun prepared(accepted: Int): UnixSocket {
        try {
            MacosCalls.closeOnExec(accepted)
            MacosCalls.nonBlocking(accepted, isNonBlocking = false)
            return MacosSocket(accepted)
        } catch (failure: IOException) {
            val _ = close(accepted)
            throw failure
        }
    }

    private fun released(socket: Int) {
        val _ = close(socket)
        wakes.close()
    }
}
