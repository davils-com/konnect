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
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.windows.ERROR_INSUFFICIENT_BUFFER
import platform.windows.ERROR_PROC_NOT_FOUND
import platform.windows.FALSE
import platform.windows.LocalFree

private const val TERMINATOR: UShort = 0u

internal object SidTexts {
    fun written(sid: COpaquePointer?, target: CharArray): NativeResult = memScoped { textOf(sid, target) }

    private fun MemScope.textOf(sid: COpaquePointer?, target: CharArray): NativeResult {
        val convert = Win32Calls.sidToText ?: return Win32Calls.failure(ERROR_PROC_NOT_FOUND)
        val text = alloc<CPointerVar<UShortVar>>()
        val isConverted = convert(sid, text.ptr) != FALSE
        val converted = text.value.takeIf { isConverted }
        val copied = converted?.let { found -> copied(found, target) } ?: Win32Calls.lastError()
        val _ = converted?.let { found -> LocalFree(found) }
        return copied
    }

    private fun copied(text: CPointer<UShortVar>, target: CharArray): NativeResult {
        val length = (0..target.size).firstOrNull { index -> text[index] == TERMINATOR }
        if (length == null || length >= target.size) return Win32Calls.failure(ERROR_INSUFFICIENT_BUFFER)
        for (index in 0 until length) target[index] = text[index].toInt().toChar()
        return Win32Calls.success(length.toLong())
    }
}
