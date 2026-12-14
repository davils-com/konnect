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

package com.davils.konnect.ipc.core

import com.davils.konnect.ipc.core.transport.environment.IpcEnvironment
import com.davils.konnect.ipc.core.transport.environment.SystemIpcEnvironment
import com.davils.konnect.ipc.core.transport.unix.JdkUnixSocketApi
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.core.transport.windows.NamedPipeApi
import com.davils.konnect.ipc.core.transport.windows.NativeNamedPipeLoader
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.platform.NativeLibrary

internal actual fun platformEnvironment(): IpcEnvironment = SystemIpcEnvironment

internal actual fun platformUnixSockets(): UnixSocketApi? = JdkUnixSocketApi

internal actual fun platformNamedPipes(): NamedPipeApi? {
    val library = NativeLibrary(NativeNamedPipeLoader)
    return library.api
}
