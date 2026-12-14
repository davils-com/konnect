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

import com.davils.katalog.files.FilePath
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_UNIX
import platform.posix.EINTR
import platform.posix.ENAMETOOLONG
import platform.posix.FD_CLOEXEC
import platform.posix.F_GETFL
import platform.posix.F_SETFD
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getpwuid_r
import platform.posix.passwd
import platform.posix.sockaddr
import platform.posix.socklen_t
import platform.posix.uid_t

private const val NAME_BUFFER: Int = 16_384
private const val SOCKET_PATH_BYTES: Int = 104
private const val ADDRESS_HEADER: Int = 2
private const val ADDRESS_BYTES: Int = ADDRESS_HEADER + SOCKET_PATH_BYTES
private const val LENGTH_FIELD: Int = 0
private const val FAMILY_FIELD: Int = 1
private const val FCNTL: String = "fcntl"
private const val TOO_LONG: String = "the path does not fit the address of a socket"

internal object MacosCalls {
    fun failed(call: String): Nothing = throw SystemCallException(code = errno.toLong(), message = call)

    fun checked(result: Int, call: String): Int {
        if (result < 0) failed(call)
        return result
    }

    inline fun retried(call: () -> Long): Long {
        var result = call()
        while (result < 0L && errno == EINTR) result = call()
        return result
    }

    fun userName(id: uid_t): String = memScoped {
        val entry = alloc<passwd>()
        val result = alloc<CPointerVar<passwd>>()
        val buffer = allocArray<ByteVar>(NAME_BUFFER)
        val _ = getpwuid_r(id, entry.ptr, buffer, NAME_BUFFER.convert(), result.ptr)
        val found = result.value?.pointed
        val name = found?.pw_name?.toKString()
        name ?: id.toString()
    }

    fun closeOnExec(descriptor: Int) {
        checked(fcntl(descriptor, F_SETFD, FD_CLOEXEC), FCNTL)
    }

    fun nonBlocking(descriptor: Int, isNonBlocking: Boolean) {
        val flags = checked(fcntl(descriptor, F_GETFL), FCNTL)
        val cleared = flags and O_NONBLOCK.inv()
        val wanted = cleared or (O_NONBLOCK.takeIf { isNonBlocking } ?: 0)
        checked(fcntl(descriptor, F_SETFL, wanted), FCNTL)
    }

    fun <T> addressed(path: FilePath, call: (CPointer<sockaddr>, socklen_t) -> T): T {
        val bytes = path.toString().encodeToByteArray()
        if (bytes.size >= SOCKET_PATH_BYTES) throw SystemCallException(code = ENAMETOOLONG.toLong(), message = TOO_LONG)
        val address = ByteArray(ADDRESS_BYTES)
        address[LENGTH_FIELD] = ADDRESS_BYTES.toByte()
        address[FAMILY_FIELD] = AF_UNIX.toByte()
        bytes.copyInto(destination = address, destinationOffset = ADDRESS_HEADER)
        return address.usePinned { pinned ->
            val start = pinned.addressOf(0)
            call(start.reinterpret(), ADDRESS_BYTES.convert())
        }
    }
}
