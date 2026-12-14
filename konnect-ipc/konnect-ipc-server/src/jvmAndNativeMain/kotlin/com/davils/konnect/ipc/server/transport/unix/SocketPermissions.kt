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

package com.davils.konnect.ipc.server.transport.unix

import com.davils.katalog.files.Permissions
import com.davils.katalog.files.permissions
import com.davils.konnect.ipc.core.access.IpcAccess

internal object SocketPermissions {
    val staging: Permissions = permissions("rwx------")

    private val sharedDirectory: Permissions = permissions("rwx--x--x")

    private val privateSocket: Permissions = permissions("rw-------")

    private val sharedSocket: Permissions = permissions("rw-rw-rw-")

    fun directory(access: IpcAccess): Permissions {
        if (access.isCurrentUserOnly) return staging
        return sharedDirectory
    }

    fun socket(access: IpcAccess): Permissions {
        if (access.isCurrentUserOnly) return privateSocket
        return sharedSocket
    }
}
