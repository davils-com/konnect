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

import com.davils.kore.core.annotation.DavilsInternal

/**
 * What lies at a path of the file system.
 *
 * @since 2.2.0
 */
@DavilsInternal
public enum class FileKind {
    /**
     * A directory.
     *
     * @since 2.2.0
     */
    Directory,

    /**
     * A Unix domain socket, bound by a process that may be gone.
     *
     * @since 2.2.0
     */
    Socket,

    /**
     * A symbolic link, whatever it leads to.
     *
     * @since 2.2.0
     */
    SymbolicLink,

    /**
     * Anything else, such as a regular file, a named pipe or a device.
     *
     * @since 2.2.0
     */
    Other,
}
