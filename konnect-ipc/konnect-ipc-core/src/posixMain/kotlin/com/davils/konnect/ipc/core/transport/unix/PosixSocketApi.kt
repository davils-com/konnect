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
import com.davils.katalog.files.Permissions
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.io.IOException
import platform.posix.EACCES
import platform.posix.EADDRINUSE
import platform.posix.EAGAIN
import platform.posix.ECONNREFUSED
import platform.posix.EEXIST
import platform.posix.ELOOP
import platform.posix.ENOENT
import platform.posix.ENOTDIR
import platform.posix.F_WRLCK
import platform.posix.O_CLOEXEC
import platform.posix.O_CREAT
import platform.posix.O_DIRECTORY
import platform.posix.O_NOFOLLOW
import platform.posix.O_RDONLY
import platform.posix.O_RDWR
import platform.posix.SEEK_SET
import platform.posix.SOMAXCONN
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.W_OK
import platform.posix.access
import platform.posix.close
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.link
import platform.posix.listen
import platform.posix.lstat
import platform.posix.memset
import platform.posix.open
import platform.posix.remove
import platform.posix.stat
import platform.posix.unlink

private const val DIRECTORY_MODE: Int = 0x1FF
private const val LOCK_MODE: Int = 0x180
private const val FCNTL: String = "fcntl"
private const val IN_USE: String = "another socket holds the path"
private const val REFUSED: String = "no socket listens at the path"
private const val LINKED: String = "the path is a symbolic link"
private const val NO_DIRECTORY: String = "the path is no directory"

@DavilsPlatformBinding
internal object PosixSocketApi : UnixSocketApi {
    override fun exists(path: FilePath): Boolean = modeOf(path) != null

    override fun kindOf(path: FilePath): FileKind? = linkModeOf(path)?.let(::fileKindOf)

    override fun isWritable(path: FilePath): Boolean = access(path.toString(), W_OK) == 0

    override fun createDirectories(path: FilePath) {
        val ancestors = generateSequence(path) { directory -> directory.parent }
        val missing = ancestors.takeWhile { directory -> !exists(directory) }.toList()
        missing.asReversed().forEach(::created)
        val mode = modeOf(path) ?: PosixCalls.failed("stat")
        if (mode and S_IFMT != S_IFDIR) throw SystemCallException(code = ENOTDIR.toLong(), message = NO_DIRECTORY)
    }

    override fun owner(path: FilePath): String = memScoped {
        val status = alloc<stat>()
        PosixCalls.checked(lstat(path.toString(), status.ptr), "lstat")
        PosixCalls.userName(status.st_uid)
    }

    override fun restrict(path: FilePath, permissions: Permissions) {
        when (kindOf(path)) {
            FileKind.Directory -> restrictDirectory(path, permissions)

            FileKind.SymbolicLink -> throw SystemCallException(code = ELOOP.toLong(), message = LINKED)

            FileKind.Socket,
            FileKind.Other,
            null,
            -> PosixCalls.checked(changedMode(path, permissions.mode), "chmod")
        }
    }

    override fun delete(path: FilePath) {
        if (remove(path.toString()) != 0 && errno != ENOENT) PosixCalls.failed("remove")
    }

    override fun move(source: FilePath, target: FilePath) {
        val isLinked = link(source.toString(), target.toString()) == 0
        if (!isLinked && errno == EEXIST) throw AddressInUseException(IN_USE)
        if (!isLinked) PosixCalls.failed("link")
        PosixCalls.checked(unlink(source.toString()), "unlink")
    }

    override fun lock(path: FilePath): AutoCloseable? {
        val flags = O_RDWR or O_CREAT or O_NOFOLLOW or O_CLOEXEC
        val descriptor = PosixCalls.checked(open(path.toString(), flags, LOCK_MODE), "open")
        val held = LockDescriptor(descriptor) { value -> val _ = close(value) }
        var isHeld = false
        try {
            isHeld = isLocked(descriptor)
            return held.takeIf { isHeld }
        } finally {
            if (!isHeld) held.close()
        }
    }

    override fun bind(path: FilePath): UnixServerSocket {
        val socket = openedSocket()
        try {
            val bound = addressed(path) { address, length -> platform.posix.bind(socket, address, length) }
            if (bound < 0 && errno == EADDRINUSE) throw AddressInUseException(IN_USE)
            PosixCalls.checked(bound, "bind")
            PosixCalls.checked(listen(socket, SOMAXCONN), "listen")
            return PosixServerSocket(socket, openedWakePipe())
        } catch (failure: IOException) {
            val _ = close(socket)
            throw failure
        }
    }

    override fun connect(path: FilePath): UnixSocket {
        val socket = openedSocket()
        try {
            val connected = addressed(path) { address, length ->
                platform.posix.connect(socket, address, length)
            }
            if (connected < 0 && errno == ECONNREFUSED) throw ConnectionRefusedException(REFUSED)
            PosixCalls.checked(connected, "connect")
            PosixCalls.nonBlocking(socket, isNonBlocking = false)
            return PosixSocket(socket)
        } catch (failure: IOException) {
            val _ = close(socket)
            throw failure
        }
    }

    private fun restrictDirectory(path: FilePath, permissions: Permissions) {
        val flags = O_RDONLY or O_DIRECTORY or O_NOFOLLOW or O_CLOEXEC
        val directory = PosixCalls.checked(open(path.toString(), flags), "open")
        try {
            PosixCalls.checked(changedMode(directory, permissions.mode), "fchmod")
        } finally {
            val _ = close(directory)
        }
    }

    private fun created(directory: FilePath) {
        if (madeDirectory(directory, DIRECTORY_MODE) != 0 && errno != EEXIST) PosixCalls.failed("mkdir")
    }

    private fun isLocked(descriptor: Int): Boolean = memScoped {
        val request = alloc<flock>()
        val _ = memset(request.ptr, 0, sizeOf<flock>().convert())
        request.l_type = F_WRLCK.convert()
        request.l_whence = SEEK_SET.convert()
        val result = fcntl(descriptor, fileLockCommand(), request.ptr)
        val isTaken = result < 0 && (errno == EAGAIN || errno == EACCES)
        if (result < 0 && !isTaken) PosixCalls.failed(FCNTL)
        result == 0
    }
}
