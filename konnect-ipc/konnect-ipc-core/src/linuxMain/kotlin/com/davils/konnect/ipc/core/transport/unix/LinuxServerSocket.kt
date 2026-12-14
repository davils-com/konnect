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
import platform.linux.SYS_accept4
import platform.posix.EAGAIN
import platform.posix.ECONNABORTED
import platform.posix.POLLIN
import platform.posix.SOCK_CLOEXEC
import platform.posix.close
import platform.posix.errno
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.syscall

private const val WAIT_FOREVER: Int = -1
private const val DRAIN_BYTES: Int = 64
private const val NO_ADDRESS: Long = 0L
private val transient: Set<Int> = setOf(EAGAIN, ECONNABORTED)

@DavilsPlatformBinding
internal class LinuxServerSocket(socket: Int, private val wakes: WakePipe) : UnixServerSocket {
    private val descriptor = SocketDescriptor(
        value = socket,
        abort = { _ -> wakes.wake() },
        release = { value -> released(value) },
    )

    override fun accept(): UnixSocket? = descriptor.use { socket -> acceptedFrom(socket) }

    private fun acceptedFrom(socket: Int): UnixSocket? {
        if (!isReadable(socket)) return null
        val accepted = LinuxCalls.retried {
            syscall(SYS_accept4.toLong(), socket.toLong(), NO_ADDRESS, NO_ADDRESS, SOCK_CLOEXEC.toLong())
        }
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
        LinuxCalls.retried { poll(watched, 2.convert(), WAIT_FOREVER).toLong() }.let { ready ->
            LinuxCalls.checked(ready.toInt(), "poll")
        }
        val isWoken = watched[1].revents.toInt() != 0
        if (isWoken) wakes.drain(DRAIN_BYTES)
        !isWoken && watched[0].revents.toInt() != 0
    }

    private fun connected(accepted: Int): UnixSocket? {
        if (accepted >= 0) return LinuxSocket(accepted)
        if (errno in transient) return null
        LinuxCalls.failed("accept")
    }

    private fun released(socket: Int) {
        val _ = close(socket)
        wakes.close()
    }
}
