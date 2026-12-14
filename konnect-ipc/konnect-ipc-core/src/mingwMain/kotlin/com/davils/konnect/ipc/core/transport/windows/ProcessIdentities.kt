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
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.ERROR_INSUFFICIENT_BUFFER
import platform.windows.ERROR_INVALID_PARAMETER
import platform.windows.ERROR_PROC_NOT_FOUND
import platform.windows.FALSE
import platform.windows.GetTokenInformation
import platform.windows.LocalFree
import platform.windows.OpenProcess
import platform.windows.OpenProcessToken
import platform.windows.PROCESS_QUERY_LIMITED_INFORMATION
import platform.windows.TOKEN_QUERY
import platform.windows.TokenUser

private const val TERMINATOR: UShort = 0u
private val processIds: LongRange = 0L..UInt.MAX_VALUE.toLong()

internal object ProcessIdentities {
    fun userSid(processId: Long, target: CharArray): NativeResult {
        if (processId !in processIds) return Win32Calls.failure(ERROR_INVALID_PARAMETER)
        val process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION.toUInt(), FALSE, processId.toUInt())
        val found = process?.let { opened -> memScoped { tokenOf(opened, target) } } ?: Win32Calls.lastError()
        val _ = process?.let { opened -> CloseHandle(opened) }
        return found
    }

    private fun MemScope.tokenOf(process: COpaquePointer, target: CharArray): NativeResult {
        val token = alloc<COpaquePointerVar>()
        if (OpenProcessToken(process, TOKEN_QUERY.toUInt(), token.ptr) == FALSE) return Win32Calls.lastError()
        val found = userOf(token.value, target)
        val _ = CloseHandle(token.value)
        return found
    }

    private fun MemScope.userOf(token: COpaquePointer?, target: CharArray): NativeResult {
        val needed = alloc<UIntVar>()
        val isSized = GetTokenInformation(token, TokenUser, null, 0u, needed.ptr) != FALSE || needed.value > 0u
        if (!isSized) return Win32Calls.lastError()
        return userRead(token = token, size = needed.value, target = target)
    }

    private fun MemScope.userRead(token: COpaquePointer?, size: UInt, target: CharArray): NativeResult {
        val user = allocArray<ByteVar>(size.toInt())
        val needed = alloc<UIntVar>()
        if (GetTokenInformation(token, TokenUser, user, size, needed.ptr) == FALSE) return Win32Calls.lastError()
        val sid = user.reinterpret<COpaquePointerVar>().pointed.value
        return textOf(sid, target)
    }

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
