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
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import com.davils.kore.core.processVariable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.value
import platform.windows.FALSE
import platform.windows.GetTempPathW
import platform.windows.GetUserNameW

private const val NAME_CHARACTERS: Int = 257
private const val PATH_CHARACTERS: Int = 32_767
private const val FALLBACK: String = "C:\\Windows\\Temp"

@DavilsPlatformBinding
internal object WindowsEnvironment : IpcEnvironment {
    override val userName: String
        get() = memScoped {
            val buffer = allocArray<UShortVar>(NAME_CHARACTERS)
            val size = alloc<UIntVar>()
            size.value = NAME_CHARACTERS.toUInt()
            val isRead = GetUserNameW(buffer, size.ptr) != FALSE
            val name = buffer.toKStringFromUtf16().takeIf { isRead }
            name.orEmpty()
        }

    override val temporaryDirectory: FilePath
        get() {
            val directory = memScoped {
                val buffer = allocArray<UShortVar>(PATH_CHARACTERS)
                val length = GetTempPathW(PATH_CHARACTERS.toUInt(), buffer)
                buffer.toKStringFromUtf16().takeIf { length in 1u..PATH_CHARACTERS.toUInt() }
            }
            return FilePath.parse(directory ?: FALLBACK, PathStyle.Windows)
        }

    override fun variable(name: String): String? = processVariable(name)
}
