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
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.linux.SYS_accept4
import platform.linux.SYS_pipe2
import platform.linux.sockaddr_un
import platform.posix.AF_UNIX
import platform.posix.ENOENT
import platform.posix.O_CLOEXEC
import platform.posix.O_NONBLOCK
import platform.posix.SOCK_CLOEXEC
import platform.posix.SOCK_NONBLOCK
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_PEERCRED
import platform.posix.chmod
import platform.posix.errno
import platform.posix.fchmod
import platform.posix.getsockopt
import platform.posix.lstat
import platform.posix.memset
import platform.posix.mkdir
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.sockaddr
import platform.posix.socket
import platform.posix.socklen_t
import platform.posix.socklen_tVar
import platform.posix.stat
import platform.posix.syscall
import platform.posix.uid_t

private const val SOCKET_PATH_BYTES: Int = 108
private const val OPEN_FILE_LOCK: Int = 37
private const val WAIT_FOREVER: Int = -1
private const val NO_ADDRESS: Long = 0L
private const val CREDENTIAL_FIELDS: Int = 3
private const val USER_FIELD: Int = 1
private const val FIELD_BYTES: Int = 4

internal actual fun openedSocket(): Int =
    PosixCalls.checked(socket(AF_UNIX, SOCK_STREAM or SOCK_CLOEXEC or SOCK_NONBLOCK, 0), "socket")

internal actual fun acceptedSocket(socket: Int): Int {
    val accepted = PosixCalls.retried {
        syscall(SYS_accept4.toLong(), socket.toLong(), NO_ADDRESS, NO_ADDRESS, SOCK_CLOEXEC.toLong())
    }
    return accepted.toInt()
}

internal actual fun peerUserId(socket: Int): uid_t = memScoped {
    val credentials = allocArray<IntVar>(CREDENTIAL_FIELDS)
    val length = alloc<socklen_tVar>()
    length.value = (CREDENTIAL_FIELDS * FIELD_BYTES).convert()
    PosixCalls.checked(getsockopt(socket, SOL_SOCKET, SO_PEERCRED, credentials, length.ptr), "getsockopt")
    credentials[USER_FIELD].convert()
}

internal actual fun openedWakePipe(): WakePipe = memScoped {
    val ends = allocArray<IntVar>(2)
    val created = syscall(SYS_pipe2.toLong(), ends, (O_CLOEXEC or O_NONBLOCK).toLong())
    PosixCalls.checked(created.toInt(), "pipe2")
    WakePipe(readEnd = ends[0], writeEnd = ends[1])
}

internal actual fun polled(watched: CArrayPointer<pollfd>, count: Int): Int =
    poll(watched, count.convert(), WAIT_FOREVER)

internal actual fun <T> addressed(path: FilePath, call: (CPointer<sockaddr>, socklen_t) -> T): T {
    val bytes = PosixCalls.socketPath(path, SOCKET_PATH_BYTES)
    return memScoped {
        val address = alloc<sockaddr_un>()
        val _ = memset(address.ptr, 0, sizeOf<sockaddr_un>().convert())
        address.sun_family = AF_UNIX.convert()
        bytes.forEachIndexed { index, byte -> address.sun_path[index] = byte }
        call(address.ptr.reinterpret(), sizeOf<sockaddr_un>().convert())
    }
}

internal actual fun fileLockCommand(): Int = OPEN_FILE_LOCK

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
