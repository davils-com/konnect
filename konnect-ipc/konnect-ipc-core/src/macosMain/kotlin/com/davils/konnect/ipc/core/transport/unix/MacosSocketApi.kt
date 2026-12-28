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
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.io.IOException
import platform.posix.AF_UNIX
import platform.posix.EACCES
import platform.posix.EADDRINUSE
import platform.posix.EAGAIN
import platform.posix.ECONNREFUSED
import platform.posix.EEXIST
import platform.posix.ELOOP
import platform.posix.ENOENT
import platform.posix.ENOTDIR
import platform.posix.F_OFD_SETLK
import platform.posix.F_WRLCK
import platform.posix.O_CLOEXEC
import platform.posix.O_CREAT
import platform.posix.O_DIRECTORY
import platform.posix.O_NOFOLLOW
import platform.posix.O_RDONLY
import platform.posix.O_RDWR
import platform.posix.SEEK_SET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SOMAXCONN
import platform.posix.SO_NOSIGPIPE
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.W_OK
import platform.posix.access
import platform.posix.chmod
import platform.posix.close
import platform.posix.errno
import platform.posix.fchmod
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.link
import platform.posix.listen
import platform.posix.lstat
import platform.posix.memset
import platform.posix.mkdir
import platform.posix.open
import platform.posix.pipe
import platform.posix.remove
import platform.posix.setsockopt
import platform.posix.socket
import platform.posix.stat
import platform.posix.unlink

private const val DIRECTORY_MODE: Int = 0x1FF
private const val LOCK_MODE: Int = 0x180
private const val IN_USE: String = "another socket holds the path"
private const val REFUSED: String = "no socket listens at the path"
private const val LINKED: String = "the path is a symbolic link"
private const val NO_DIRECTORY: String = "the path is no directory"

@DavilsPlatformBinding
internal object MacosSocketApi : UnixSocketApi {
    override fun exists(path: FilePath): Boolean = modeOf(path) != null

    override fun kindOf(path: FilePath): FileKind? = memScoped {
        val status = alloc<stat>()
        val isFound = lstat(path.toString(), status.ptr) == 0
        if (!isFound && errno != ENOENT) MacosCalls.failed("lstat")
        val mode = status.st_mode.toInt()
        fileKindOf(mode).takeIf { isFound }
    }

    override fun isWritable(path: FilePath): Boolean = access(path.toString(), W_OK) == 0

    override fun createDirectories(path: FilePath) {
        val ancestors = generateSequence(path) { directory -> directory.parent }
        val missing = ancestors.takeWhile { directory -> !exists(directory) }.toList()
        missing.asReversed().forEach(::created)
        val mode = modeOf(path) ?: MacosCalls.failed("stat")
        if (mode and S_IFMT != S_IFDIR) throw SystemCallException(code = ENOTDIR.toLong(), message = NO_DIRECTORY)
    }

    override fun owner(path: FilePath): String = memScoped {
        val status = alloc<stat>()
        MacosCalls.checked(lstat(path.toString(), status.ptr), "lstat")
        MacosCalls.userName(status.st_uid)
    }

    override fun restrict(path: FilePath, permissions: Permissions) {
        when (kindOf(path)) {
            FileKind.Directory -> restrictDirectory(path, permissions)

            FileKind.SymbolicLink -> throw SystemCallException(code = ELOOP.toLong(), message = LINKED)

            FileKind.Socket,
            FileKind.Other,
            null,
            -> MacosCalls.checked(chmod(path.toString(), permissions.mode.convert()), "chmod")
        }
    }

    override fun delete(path: FilePath) {
        if (remove(path.toString()) != 0 && errno != ENOENT) MacosCalls.failed("remove")
    }

    override fun move(source: FilePath, target: FilePath) {
        val isLinked = link(source.toString(), target.toString()) == 0
        if (!isLinked && errno == EEXIST) throw AddressInUseException(IN_USE)
        if (!isLinked) MacosCalls.failed("link")
        MacosCalls.checked(unlink(source.toString()), "unlink")
    }

    override fun lock(path: FilePath): AutoCloseable? {
        val flags = O_RDWR or O_CREAT or O_NOFOLLOW or O_CLOEXEC
        val descriptor = MacosCalls.checked(open(path.toString(), flags, LOCK_MODE), "open")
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
        val socket = opened()
        try {
            val bound = MacosCalls.addressed(path) { address, length -> platform.posix.bind(socket, address, length) }
            if (bound < 0 && errno == EADDRINUSE) throw AddressInUseException(IN_USE)
            MacosCalls.checked(bound, "bind")
            MacosCalls.checked(listen(socket, SOMAXCONN), "listen")
            return MacosServerSocket(socket, wakePipe())
        } catch (failure: IOException) {
            val _ = close(socket)
            throw failure
        }
    }

    override fun connect(path: FilePath): UnixSocket {
        val socket = opened()
        try {
            val connected = MacosCalls.addressed(path) { address, length ->
                platform.posix.connect(socket, address, length)
            }
            if (connected < 0 && errno == ECONNREFUSED) throw ConnectionRefusedException(REFUSED)
            MacosCalls.checked(connected, "connect")
            blocked(socket)
            return MacosSocket(socket)
        } catch (failure: IOException) {
            val _ = close(socket)
            throw failure
        }
    }

    private fun opened(): Int {
        val socket = MacosCalls.checked(socket(AF_UNIX, SOCK_STREAM, 0), "socket")
        try {
            MacosCalls.closeOnExec(socket)
            MacosCalls.nonBlocking(socket, isNonBlocking = true)
            silenced(socket)
            return socket
        } catch (failure: IOException) {
            val _ = close(socket)
            throw failure
        }
    }

    private fun blocked(socket: Int) {
        MacosCalls.nonBlocking(socket, isNonBlocking = false)
    }

    private fun wakePipe(): WakePipe = memScoped {
        val ends = allocArray<IntVar>(2)
        MacosCalls.checked(pipe(ends), "pipe")
        val wakes = WakePipe(readEnd = ends[0], writeEnd = ends[1])
        try {
            listOf(ends[0], ends[1]).forEach { end ->
                MacosCalls.closeOnExec(end)
                MacosCalls.nonBlocking(end, isNonBlocking = true)
            }
        } catch (failure: IOException) {
            wakes.close()
            throw failure
        }
        wakes
    }

    private fun silenced(socket: Int) = memScoped {
        val enabled = alloc<IntVar>()
        enabled.value = 1
        val size = sizeOf<IntVar>().convert<UInt>()
        MacosCalls.checked(setsockopt(socket, SOL_SOCKET, SO_NOSIGPIPE, enabled.ptr, size), "setsockopt")
    }

    private fun restrictDirectory(path: FilePath, permissions: Permissions) {
        val flags = O_RDONLY or O_DIRECTORY or O_NOFOLLOW or O_CLOEXEC
        val directory = MacosCalls.checked(open(path.toString(), flags), "open")
        try {
            MacosCalls.checked(fchmod(directory, permissions.mode.convert()), "fchmod")
        } finally {
            val _ = close(directory)
        }
    }

    private fun created(directory: FilePath) {
        if (mkdir(directory.toString(), DIRECTORY_MODE.convert()) != 0 && errno != EEXIST) MacosCalls.failed("mkdir")
    }

    private fun isLocked(descriptor: Int): Boolean = memScoped {
        val request = alloc<flock>()
        val _ = memset(request.ptr, 0, sizeOf<flock>().convert())
        request.l_type = F_WRLCK.convert()
        request.l_whence = SEEK_SET.convert()
        val result = fcntl(descriptor, F_OFD_SETLK, request.ptr)
        val isTaken = result < 0 && (errno == EAGAIN || errno == EACCES)
        if (result < 0 && !isTaken) MacosCalls.failed("fcntl")
        result == 0
    }

    private fun modeOf(path: FilePath): Int? = memScoped {
        val status = alloc<stat>()
        val isFound = stat(path.toString(), status.ptr) == 0
        status.st_mode.toInt().takeIf { isFound }
    }
}
