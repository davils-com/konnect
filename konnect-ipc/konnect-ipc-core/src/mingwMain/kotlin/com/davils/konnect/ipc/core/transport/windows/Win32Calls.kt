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

package com.davils.konnect.ipc.core.transport.windows

import com.davils.konnect.ipc.core.transport.NativeResult
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import platform.windows.GetLastError
import platform.windows.GetProcAddress
import platform.windows.HINSTANCE__
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LOAD_LIBRARY_SEARCH_SYSTEM32
import platform.windows.LoadLibraryExW

@DavilsPlatformBinding
internal object Win32Calls {
    private val advapi: CPointer<HINSTANCE__>? =
        LoadLibraryExW("advapi32.dll", null, LOAD_LIBRARY_SEARCH_SYSTEM32.toUInt())

    val textToDescriptor: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?, COpaquePointer?) -> Int>>? =
        symbol(name = "ConvertStringSecurityDescriptorToSecurityDescriptorW")

    val sidToText: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>? =
        symbol(name = "ConvertSidToStringSidW")

    fun lastError(): NativeResult = NativeResult.failure(GetLastError().toLong())

    fun failure(code: Int): NativeResult = NativeResult.failure(code.toLong())

    fun success(value: Long): NativeResult = NativeResult.success(value)

    fun handleOf(value: Long): CPointer<CPointed>? = value.toCPointer()

    fun ofHandle(handle: CPointer<*>?): NativeResult {
        val value = handle.toLong()
        if (handle == null || value == INVALID_HANDLE_VALUE.toLong()) return lastError()
        return success(value)
    }

    fun ofBoolean(isDone: Int, value: Long): NativeResult {
        if (isDone == 0) return lastError()
        return success(value)
    }

    private fun <T : CFunction<*>> symbol(name: String): CPointer<T>? =
        advapi?.let { found -> GetProcAddress(found, name) }?.reinterpret()
}
