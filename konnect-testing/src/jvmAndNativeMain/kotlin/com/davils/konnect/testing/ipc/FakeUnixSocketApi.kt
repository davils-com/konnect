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

@file:OptIn(DavilsInternal::class)

package com.davils.konnect.testing.ipc

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.Permissions
import com.davils.konnect.ipc.core.transport.unix.AddressInUseException
import com.davils.konnect.ipc.core.transport.unix.FileKind
import com.davils.konnect.ipc.core.transport.unix.UnixServerSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.collection.immutableList
import com.davils.kore.core.collection.immutableMap
import com.davils.kore.core.collection.immutableSet
import com.davils.kore.core.concurrency.guard
import kotlinx.io.IOException

private const val SOCKET_SUFFIX: String = ".sock"
private const val TAKEN: String = "the target exists"

/**
 * A file system in memory with Unix sockets that fail where they were told to.
 *
 * A path that exists from the start, was bound or was moved to is a socket, a created directory is a directory and a
 * lock file is another kind of file, unless [place] says what it is. It is safe to use from several threads.
 *
 * @param existing the paths that exist from the start.
 * @param owner the owner of every path; [FakeIpcEnvironment.USER] by default.
 * @param isWritable whether every path is writable.
 * @param directoryFailure what creating a directory throws, or `null` for nothing.
 * @param bindFailure what binding throws, or `null` for nothing.
 * @param restrictFailure what restricting a socket, a path ending in `.sock`, throws, or `null` for nothing.
 * @param moveFailure what moving a path throws, or `null` for nothing; a move to a path that exists throws
 *   [AddressInUseException] since 2.1.0.
 * @param connecting creates the socket a connect returns.
 * @property server the server socket every bind returns.
 * @since 1.0.0
 */
@DavilsInternal
public class FakeUnixSocketApi(
    existing: Set<FilePath> = emptySet(),
    private val owner: String = FakeIpcEnvironment.USER,
    private val isWritable: Boolean = true,
    private val directoryFailure: IOException? = null,
    private val bindFailure: IOException? = null,
    private val restrictFailure: IOException? = null,
    private val moveFailure: IOException? = null,
    private val connecting: (FilePath) -> UnixSocket = { FakeUnixSocket() },
    public val server: FakeUnixServerSocket = FakeUnixServerSocket(),
) : UnixSocketApi {
    private val paths: MutableSet<FilePath> = existing.toMutableSet()

    private val kinds: MutableMap<FilePath, FileKind> = HashMap()

    private val restricted: MutableMap<FilePath, Permissions> = LinkedHashMap()

    private val deletedPaths: MutableList<FilePath> = ArrayList()

    private val movedPaths: MutableList<Pair<FilePath, FilePath>> = ArrayList()

    private val lockedPaths: MutableSet<FilePath> = LinkedHashSet()

    private val lock = guard()

    /**
     * The permissions each path was restricted to.
     *
     * @since 1.0.0
     */
    public val permissions: Map<FilePath, Permissions> get() = lock.locked { restricted.immutableMap() }

    /**
     * The paths that were deleted, in order.
     *
     * @since 1.0.0
     */
    public val deleted: List<FilePath> get() = lock.locked { deletedPaths.immutableList() }

    /**
     * The moves that succeeded, in order, each as its source and its target.
     *
     * @since 1.0.0
     */
    public val moved: List<Pair<FilePath, FilePath>> get() = lock.locked { movedPaths.immutableList() }

    /**
     * The lock files whose lock is held now.
     *
     * @since 2.1.0
     */
    public val locked: Set<FilePath> get() = lock.locked { lockedPaths.immutableSet() }

    /**
     * Places something of [kind] at [path], such as a regular file or a symbolic link where a server wants its socket.
     *
     * @param path the path.
     * @param kind what lies there from now on.
     * @since 2.2.0
     */
    public fun place(path: FilePath, kind: FileKind) {
        lock.locked {
            paths += path
            kinds[path] = kind
        }
    }

    override fun kindOf(path: FilePath): FileKind? = lock.locked {
        val kind = kinds[path] ?: FileKind.Socket
        kind.takeIf { path in paths }
    }

    override fun exists(path: FilePath): Boolean = lock.locked { path in paths }

    override fun isWritable(path: FilePath): Boolean = isWritable

    override fun createDirectories(path: FilePath) {
        if (directoryFailure != null) throw directoryFailure
        lock.locked {
            paths += path
            val _ = kinds.getOrPut(path) { FileKind.Directory }
        }
    }

    override fun owner(path: FilePath): String = owner

    override fun restrict(path: FilePath, permissions: Permissions) {
        val name = path.fileName?.toString().orEmpty()
        val isSocket = name.endsWith(SOCKET_SUFFIX)
        if (restrictFailure != null && isSocket) throw restrictFailure
        lock.locked { restricted[path] = permissions }
    }

    override fun delete(path: FilePath) {
        lock.locked {
            deletedPaths += path
            paths -= path
            kinds -= path
        }
    }

    override fun move(source: FilePath, target: FilePath) {
        if (moveFailure != null) throw moveFailure
        lock.locked {
            if (target in paths) throw AddressInUseException(TAKEN)
            paths -= source
            paths += target
            movedPaths += source to target
        }
    }

    override fun lock(path: FilePath): AutoCloseable? = lock.locked {
        val isFree = lockedPaths.add(path)
        if (isFree) paths += path
        val _ = kinds.getOrPut(path) { FileKind.Other }
        AutoCloseable { lock.locked { lockedPaths -= path } }.takeIf { isFree }
    }

    override fun bind(path: FilePath): UnixServerSocket {
        if (bindFailure != null) throw bindFailure
        lock.locked { paths += path }
        return server
    }

    override fun connect(path: FilePath): UnixSocket = connecting(path)
}
