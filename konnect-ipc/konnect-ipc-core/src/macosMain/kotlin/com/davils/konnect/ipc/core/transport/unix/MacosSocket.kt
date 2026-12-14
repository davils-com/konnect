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
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.MSG_NOSIGNAL
import platform.posix.SHUT_RDWR
import platform.posix.SHUT_WR
import platform.posix.close
import platform.posix.getpeereid
import platform.posix.recv
import platform.posix.send
import platform.posix.shutdown

private const val CLOSED: String = "the socket is closed"

@DavilsPlatformBinding
internal class MacosSocket(socket: Int) : UnixSocket {
    private val descriptor = SocketDescriptor(
        value = socket,
        abort = { value -> val _ = shutdown(value, SHUT_RDWR) },
        release = { value -> val _ = close(value) },
    )

    override fun peerUser(): String = descriptor.use { socket ->
        memScoped {
            val user = alloc<UIntVar>()
            val group = alloc<UIntVar>()
            MacosCalls.checked(getpeereid(socket, user.ptr, group.ptr), "getpeereid")
            MacosCalls.userName(user.value)
        }
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int =
        descriptor.use { socket -> receive(socket = socket, target = target, offset = offset, length = length) }

    override fun write(source: ByteArray, offset: Int, length: Int): Int =
        descriptor.use { socket -> transmit(socket = socket, source = source, offset = offset, length = length) }

    override fun shutdownOutput() {
        descriptor.use { socket -> MacosCalls.checked(shutdown(socket, SHUT_WR), "shutdown") }
    }

    override fun close() {
        descriptor.close()
    }

    private fun receive(socket: Int, target: ByteArray, offset: Int, length: Int): Int {
        checkRange(target, offset, length)
        if (length == 0) return 0
        val count = target.usePinned { pinned ->
            MacosCalls.retried { recv(socket, pinned.addressOf(offset), length.convert(), 0) }
        }
        return received(count)
    }

    private fun transmit(socket: Int, source: ByteArray, offset: Int, length: Int): Int {
        checkRange(source, offset, length)
        if (length == 0) return 0
        val count = source.usePinned { pinned ->
            MacosCalls.retried { send(socket, pinned.addressOf(offset), length.convert(), MSG_NOSIGNAL) }
        }
        return sent(count)
    }

    private fun received(count: Long): Int {
        if (count == 0L) return ended()
        return sent(count)
    }

    private fun ended(): Int {
        if (descriptor.isClosing) throw SocketClosedException(CLOSED)
        return -1
    }

    private fun sent(count: Long): Int {
        if (count >= 0L) return count.toInt()
        if (descriptor.isClosing) throw SocketClosedException(CLOSED)
        MacosCalls.failed("transfer")
    }
}
