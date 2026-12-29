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
import kotlinx.cinterop.CArrayPointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.io.IOException
import platform.posix.AF_UNIX
import platform.posix.ENOENT
import platform.posix.F_OFD_SETLK
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_NOSIGPIPE
import platform.posix.accept
import platform.posix.chmod
import platform.posix.close
import platform.posix.errno
import platform.posix.fchmod
import platform.posix.getpeereid
import platform.posix.lstat
import platform.posix.mkdir
import platform.posix.pipe
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.setsockopt
import platform.posix.sockaddr
import platform.posix.socket
import platform.posix.socklen_t
import platform.posix.stat
import platform.posix.uid_t

private const val SOCKET_PATH_BYTES: Int = 104
private const val ADDRESS_HEADER: Int = 2
private const val ADDRESS_BYTES: Int = ADDRESS_HEADER + SOCKET_PATH_BYTES
private const val LENGTH_FIELD: Int = 0
private const val FAMILY_FIELD: Int = 1
private const val WAIT_FOREVER: Int = -1

internal actual fun openedSocket(): Int {
    val socket = PosixCalls.checked(socket(AF_UNIX, SOCK_STREAM, 0), "socket")
    try {
        PosixCalls.closeOnExec(socket)
        PosixCalls.nonBlocking(socket, isNonBlocking = true)
        silenced(socket)
        return socket
    } catch (failure: IOException) {
        val _ = close(socket)
        throw failure
    }
}

internal actual fun acceptedSocket(socket: Int): Int {
    val accepted = PosixCalls.retried { accept(socket, null, null).toLong() }.toInt()
    if (accepted >= 0) prepare(accepted)
    return accepted
}

internal actual fun peerUserId(socket: Int): uid_t = memScoped {
    val user = alloc<UIntVar>()
    val group = alloc<UIntVar>()
    PosixCalls.checked(getpeereid(socket, user.ptr, group.ptr), "getpeereid")
    user.value
}

internal actual fun openedWakePipe(): WakePipe = memScoped {
    val ends = allocArray<IntVar>(2)
    PosixCalls.checked(pipe(ends), "pipe")
    val wakes = WakePipe(readEnd = ends[0], writeEnd = ends[1])
    try {
        listOf(ends[0], ends[1]).forEach { end ->
            PosixCalls.closeOnExec(end)
            PosixCalls.nonBlocking(end, isNonBlocking = true)
        }
    } catch (failure: IOException) {
        wakes.close()
        throw failure
    }
    wakes
}

internal actual fun polled(watched: CArrayPointer<pollfd>, count: Int): Int =
    poll(watched, count.convert(), WAIT_FOREVER)

internal actual fun <T> addressed(path: FilePath, call: (CPointer<sockaddr>, socklen_t) -> T): T {
    val bytes = PosixCalls.socketPath(path, SOCKET_PATH_BYTES)
    val address = ByteArray(ADDRESS_BYTES)
    address[LENGTH_FIELD] = ADDRESS_BYTES.toByte()
    address[FAMILY_FIELD] = AF_UNIX.toByte()
    bytes.copyInto(destination = address, destinationOffset = ADDRESS_HEADER)
    return address.usePinned { pinned ->
        val start = pinned.addressOf(0)
        call(start.reinterpret(), ADDRESS_BYTES.convert())
    }
}

internal actual fun fileLockCommand(): Int = F_OFD_SETLK

internal actual fun modeOf(path: FilePath): Int? = memScoped {
    val status = alloc<stat>()
    val isFound = stat(path.toString(), status.ptr) == 0
    status.st_mode.toInt().takeIf { isFound }
}

internal actual fun linkModeOf(path: FilePath): Int? = memScoped {
    val status = alloc<stat>()
    val isFound = lstat(path.toString(), status.ptr) == 0
    if (!isFound && errno != ENOENT) PosixCalls.failed("lstat")
    status.st_mode.toInt().takeIf { isFound }
}

internal actual fun changedMode(path: FilePath, mode: Int): Int = chmod(path.toString(), mode.convert())

internal actual fun changedMode(descriptor: Int, mode: Int): Int = fchmod(descriptor, mode.convert())

internal actual fun madeDirectory(path: FilePath, mode: Int): Int = mkdir(path.toString(), mode.convert())

private fun prepare(accepted: Int) {
    try {
        PosixCalls.closeOnExec(accepted)
        PosixCalls.nonBlocking(accepted, isNonBlocking = false)
    } catch (failure: IOException) {
        val _ = close(accepted)
        throw failure
    }
}

private fun silenced(socket: Int) = memScoped {
    val enabled = alloc<IntVar>()
    enabled.value = 1
    val size = sizeOf<IntVar>().convert<UInt>()
    PosixCalls.checked(setsockopt(socket, SOL_SOCKET, SO_NOSIGPIPE, enabled.ptr, size), "setsockopt")
}
