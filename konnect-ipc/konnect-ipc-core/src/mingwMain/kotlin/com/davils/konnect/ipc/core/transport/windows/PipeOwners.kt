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
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.windows.ERROR_INVALID_OWNER
import platform.windows.FALSE
import platform.windows.GetKernelObjectSecurity
import platform.windows.GetSecurityDescriptorOwner
import platform.windows.OWNER_SECURITY_INFORMATION

internal object PipeOwners {
    fun ownerSid(pipe: COpaquePointer?, target: CharArray): NativeResult = memScoped {
        val needed = alloc<UIntVar>()
        val information = OWNER_SECURITY_INFORMATION.toUInt()
        val isSized = GetKernelObjectSecurity(pipe, information, null, 0u, needed.ptr) != FALSE || needed.value > 0u
        if (!isSized) return Win32Calls.lastError()
        read(pipe = pipe, size = needed.value, target = target)
    }

    private fun MemScope.read(pipe: COpaquePointer?, size: UInt, target: CharArray): NativeResult {
        val descriptor = allocArray<ByteVar>(size.toInt())
        val needed = alloc<UIntVar>()
        val information = OWNER_SECURITY_INFORMATION.toUInt()
        val isRead = GetKernelObjectSecurity(pipe, information, descriptor, size, needed.ptr) != FALSE
        if (!isRead) return Win32Calls.lastError()
        return ownerIn(descriptor, target)
    }

    private fun MemScope.ownerIn(descriptor: COpaquePointer, target: CharArray): NativeResult {
        val owner = alloc<COpaquePointerVar>()
        val isDefaulted = alloc<IntVar>()
        val isFound = GetSecurityDescriptorOwner(descriptor, owner.ptr, isDefaulted.ptr) != FALSE
        if (!isFound) return Win32Calls.lastError()
        return owner.value?.let { sid -> SidTexts.written(sid, target) } ?: Win32Calls.failure(ERROR_INVALID_OWNER)
    }
}
