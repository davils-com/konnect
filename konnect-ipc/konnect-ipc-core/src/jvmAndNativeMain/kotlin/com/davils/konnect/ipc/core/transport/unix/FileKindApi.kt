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
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.io.IOException

private const val NO_KINDS: String = "this binding cannot tell what lies at a path"

/**
 * Tells sockets, directories, links and other files apart, the part of [UnixSocketApi] a server asks before it changes
 * something it did not create.
 *
 * @since 2.2.0
 */
@DavilsInternal
public interface FileKindApi {
    /**
     * Tells what lies at [path] itself; a symbolic link is reported as one and never followed.
     *
     * A server asks before it deletes a socket left behind and before it uses a directory it manages, so it never
     * deletes a file that is no socket and never changes the target of a link somebody else placed.
     *
     * A binding written before this function existed inherits an implementation that always throws, so a server on it
     * refuses to bind instead of deleting or changing something it cannot tell apart.
     *
     * @param path the path.
     * @return the kind, or `null` if nothing lies at [path].
     * @throws kotlinx.io.IOException if the path cannot be read, or if the binding cannot tell.
     * @since 2.2.0
     */
    public fun kindOf(path: FilePath): FileKind? = throw IOException(NO_KINDS)
}
