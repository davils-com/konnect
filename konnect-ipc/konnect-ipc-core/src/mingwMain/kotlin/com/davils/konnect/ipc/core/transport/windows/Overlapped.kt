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
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.memset
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.ERROR_IO_PENDING
import platform.windows.FALSE
import platform.windows.GetLastError
import platform.windows.GetOverlappedResult
import platform.windows.OVERLAPPED
import platform.windows.TRUE

internal object Overlapped {
    fun completed(file: CPointer<CPointed>?, start: (CPointer<OVERLAPPED>) -> Int): NativeResult {
        val event = CreateEventW(null, TRUE, FALSE, null) ?: return Win32Calls.lastError()
        val result = memScoped {
            val operation = alloc<OVERLAPPED>()
            val _ = memset(operation.ptr, 0, sizeOf<OVERLAPPED>().convert())
            operation.hEvent = event
            val isStarted = start(operation.ptr)
            val started = GetLastError()
            finished(file = file, operation = operation, isStarted = isStarted, started = started)
        }
        val _ = CloseHandle(event)
        return result
    }

    private fun kotlinx.cinterop.MemScope.finished(
        file: CPointer<CPointed>?,
        operation: OVERLAPPED,
        isStarted: Int,
        started: UInt,
    ): NativeResult {
        if (isStarted == FALSE && started != ERROR_IO_PENDING.toUInt()) return NativeResult.failure(started.toLong())
        val transferred = alloc<UIntVar>()
        val isDone = GetOverlappedResult(file, operation.ptr, transferred.ptr, TRUE)
        return Win32Calls.ofBoolean(isDone, value = transferred.value.toLong())
    }
}
