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

package com.davils.konnect.ipc.core

import com.davils.knot.platform.Host
import com.davils.konnect.ipc.core.transport.environment.IpcEnvironment
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.core.transport.windows.NamedPipeApi
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding

/**
 * The primitives of the operating system that the clients and servers of Konnect are built on.
 *
 * It holds no state of its own except the named pipes, which on the JVM come from a native library that is loaded
 * once on first use and keeps the outcome of that load.
 *
 * @since 1.0.0
 */
@DavilsInternal
@DavilsPlatformBinding
public object IpcPlatform {
    /**
     * The environment of the running process: its user, its temporary directory and its environment variables.
     *
     * @since 1.0.0
     */
    public val environment: IpcEnvironment get() = platformEnvironment()

    /**
     * The Unix domain sockets of the platform, or `null` where it offers none, as on Windows under Kotlin/Native.
     *
     * @since 1.0.0
     */
    public val unixSockets: UnixSocketApi? get() = platformUnixSockets()

    /**
     * The named pipes of Windows, or `null` where the platform offers none or their native library cannot be loaded
     * on the JVM; looked up once on first use.
     *
     * @since 1.0.0
     */
    public val namedPipes: NamedPipeApi? by lazy { platformNamedPipes() }

    /**
     * The identifier of the running process, or `null` if the platform does not tell it.
     *
     * @since 1.0.0
     */
    public val currentProcessId: Long? get() = Host.current.processId
}
