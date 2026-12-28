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

package com.davils.konnect.ipc.core.transport.unix

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.Permissions
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.io.IOException

private const val NO_LOCKS: String = "this binding cannot lock files"

/**
 * The file system and the Unix domain sockets a Unix transport works with.
 *
 * Every function blocks the calling thread and may throw a [kotlinx.io.IOException]; a platform binding throws
 * [AddressInUseException], [ConnectionRefusedException] and [SocketClosedException] in place of the exceptions of its
 * platform.
 *
 * @since 1.0.0
 */
@DavilsInternal
public interface UnixSocketApi : FileKindApi {
    /**
     * Tells whether something exists at [path].
     *
     * @param path the path.
     * @return `true` if [path] exists.
     * @since 1.0.0
     */
    public fun exists(path: FilePath): Boolean

    /**
     * Tells whether the process may write to [path].
     *
     * @param path the path.
     * @return `true` if [path] is writable.
     * @since 1.0.0
     */
    public fun isWritable(path: FilePath): Boolean

    /**
     * Creates the directory [path] and every missing parent.
     *
     * @param path the directory.
     * @since 1.0.0
     */
    public fun createDirectories(path: FilePath)

    /**
     * Reads the name of the user that owns [path], or the text of its identifier when the system knows no name for it.
     *
     * Since 2.2.0 the owner is the one of [path] itself, also when it is a symbolic link; before, a link was followed.
     *
     * @param path the path.
     * @return the user name of the owner.
     * @since 1.0.0
     */
    public fun owner(path: FilePath): String

    /**
     * Sets the permissions of [path] to exactly [permissions].
     *
     * Since 2.2.0 a symbolic link at [path] is refused, and a directory is changed through a handle that was opened
     * without following one; before, the target of the link was changed.
     *
     * @param path the path.
     * @param permissions the permissions.
     * @throws kotlinx.io.IOException if the permissions cannot be set or [path] is a symbolic link.
     * @since 1.0.0
     */
    public fun restrict(path: FilePath, permissions: Permissions)

    /**
     * Deletes [path] if it exists.
     *
     * @param path the path.
     * @since 1.0.0
     */
    public fun delete(path: FilePath)

    /**
     * Moves [source] to [target] in one atomic step of the file system, so no process ever sees a moment in which
     * [target] exists half-way; both paths lie on the same file system.
     *
     * An existing [target] is never replaced, not even by a process that checked a moment before that nothing was
     * there: [target] appears through one hard link that the file system refuses when the name is taken, and only
     * then is [source] removed. Since 2.1.0; before, an existing [target] could be replaced.
     *
     * @param source the path to move, such as a socket bound in a private directory.
     * @param target the path it gets.
     * @throws AddressInUseException if something exists at [target].
     * @throws kotlinx.io.IOException if the file system cannot link [source] to [target].
     * @since 1.0.0
     */
    public fun move(source: FilePath, target: FilePath)

    /**
     * Takes the exclusive lock of the file at [path], which a server holds for as long as it listens, so a second
     * server can tell a live socket from one left behind even when the live one is too busy to answer a connect.
     *
     * The file is created with the permissions `rw-------` if it is missing, is never opened through a symbolic link
     * and stays on disk when the lock is released, so two holders never lock two different files under one name.
     * The lock belongs to the open file: the operating system releases it when the process ends, however it ends.
     * On Kotlin/Native a second open of the file in the same process is refused like one of another process; the JVM
     * refuses it as well, but closing that second open releases the lock of the operating system for the other
     * processes, so a caller asks for the lock only when it cannot tell otherwise.
     *
     * A binding written before this function existed inherits an implementation that always throws, so a server
     * on it refuses to bind instead of binding without the lock.
     *
     * @param path the lock file.
     * @return the held lock, which releases it when closed, or `null` if another holder has it.
     * @throws kotlinx.io.IOException if the file cannot be created or opened, such as when [path] is a symbolic link,
     *   or if the binding cannot lock files.
     * @since 2.1.0
     */
    public fun lock(path: FilePath): AutoCloseable? = throw IOException(NO_LOCKS)

    /**
     * Binds a server socket to [path].
     *
     * @param path the path of the socket; nothing may exist there yet.
     * @return the bound socket.
     * @throws AddressInUseException if another socket holds [path].
     * @since 1.0.0
     */
    public fun bind(path: FilePath): UnixServerSocket

    /**
     * Connects to the server socket at [path].
     *
     * @param path the path of the socket.
     * @return the connected socket.
     * @throws ConnectionRefusedException if no socket listens at [path].
     * @since 1.0.0
     */
    public fun connect(path: FilePath): UnixSocket
}
