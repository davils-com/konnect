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
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.MSG_NOSIGNAL
import platform.posix.SHUT_RDWR
import platform.posix.SHUT_WR
import platform.posix.SOL_SOCKET
import platform.posix.SO_PEERCRED
import platform.posix.close
import platform.posix.getsockopt
import platform.posix.recv
import platform.posix.send
import platform.posix.shutdown
import platform.posix.socklen_tVar

private const val CLOSED: String = "the socket is closed"
private const val CREDENTIAL_FIELDS: Int = 3
private const val USER_FIELD: Int = 1
private const val FIELD_BYTES: Int = 4

@DavilsPlatformBinding
internal class LinuxSocket(socket: Int) : UnixSocket {
    private val descriptor = SocketDescriptor(
        value = socket,
        abort = { value -> val _ = shutdown(value, SHUT_RDWR) },
        release = { value -> val _ = close(value) },
    )

    override fun peerUser(): String = descriptor.use { socket ->
        memScoped {
            val credentials = allocArray<IntVar>(CREDENTIAL_FIELDS)
            val length = alloc<socklen_tVar>()
            length.value = (CREDENTIAL_FIELDS * FIELD_BYTES).convert()
            LinuxCalls.checked(getsockopt(socket, SOL_SOCKET, SO_PEERCRED, credentials, length.ptr), "getsockopt")
            LinuxCalls.userName(credentials[USER_FIELD].convert())
        }
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int =
        descriptor.use { socket -> receive(socket = socket, target = target, offset = offset, length = length) }

    override fun write(source: ByteArray, offset: Int, length: Int): Int =
        descriptor.use { socket -> transmit(socket = socket, source = source, offset = offset, length = length) }

    override fun shutdownOutput() {
        descriptor.use { socket -> LinuxCalls.checked(shutdown(socket, SHUT_WR), "shutdown") }
    }

    override fun close() {
        descriptor.close()
    }

    private fun receive(socket: Int, target: ByteArray, offset: Int, length: Int): Int {
        checkRange(target, offset, length)
        if (length == 0) return 0
        val count = target.usePinned { pinned ->
            LinuxCalls.retried { recv(socket, pinned.addressOf(offset), length.convert(), 0) }
        }
        return received(count)
    }

    private fun transmit(socket: Int, source: ByteArray, offset: Int, length: Int): Int {
        checkRange(source, offset, length)
        if (length == 0) return 0
        val count = source.usePinned { pinned ->
            LinuxCalls.retried { send(socket, pinned.addressOf(offset), length.convert(), MSG_NOSIGNAL) }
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
        LinuxCalls.failed("transfer")
    }
}
