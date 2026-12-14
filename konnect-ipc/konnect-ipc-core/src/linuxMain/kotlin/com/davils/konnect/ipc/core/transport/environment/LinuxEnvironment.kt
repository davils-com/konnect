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

package com.davils.konnect.ipc.core.transport.environment

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.PathStyle
import com.davils.konnect.ipc.core.transport.unix.LinuxCalls
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import com.davils.kore.core.processVariable
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.geteuid

private const val TEMPORARY: String = "/tmp"

@DavilsPlatformBinding
internal object LinuxEnvironment : IpcEnvironment {
    override val userName: String get() = LinuxCalls.userName(geteuid())

    override val temporaryDirectory: FilePath get() = FilePath.parse(TEMPORARY, PathStyle.Posix)

    override fun variable(name: String): String? = processVariable(name)
}
