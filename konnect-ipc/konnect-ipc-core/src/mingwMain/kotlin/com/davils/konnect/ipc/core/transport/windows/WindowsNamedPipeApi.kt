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
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.CancelIoEx
import platform.windows.CloseHandle
import platform.windows.ConnectNamedPipe
import platform.windows.CreateFileW
import platform.windows.CreateNamedPipeW
import platform.windows.ERROR_INVALID_PARAMETER
import platform.windows.ERROR_PROC_NOT_FOUND
import platform.windows.FALSE
import platform.windows.FILE_FLAG_FIRST_PIPE_INSTANCE
import platform.windows.FILE_FLAG_OVERLAPPED
import platform.windows.GENERIC_READ
import platform.windows.GENERIC_WRITE
import platform.windows.GetNamedPipeClientProcessId
import platform.windows.GetNamedPipeServerProcessId
import platform.windows.LocalFree
import platform.windows.OPEN_EXISTING
import platform.windows.PIPE_ACCESS_DUPLEX
import platform.windows.PIPE_READMODE_BYTE
import platform.windows.PIPE_REJECT_REMOTE_CLIENTS
import platform.windows.PIPE_TYPE_BYTE
import platform.windows.PIPE_UNLIMITED_INSTANCES
import platform.windows.PIPE_WAIT
import platform.windows.ReadFile
import platform.windows.SECURITY_ATTRIBUTES
import platform.windows.SECURITY_IDENTIFICATION
import platform.windows.SECURITY_SQOS_PRESENT
import platform.windows.WaitNamedPipeW
import platform.windows.WriteFile

private const val SDDL_REVISION: UInt = 1u
private const val NO_INSTANCE_FLAGS: Int = 0
private const val DEFAULT_TIMEOUT: UInt = 0u

@DavilsPlatformBinding
internal object WindowsNamedPipeApi : NamedPipeApi {
    private val scratch: ByteArray = ByteArray(1)

    override fun createServer(
        path: String,
        securityDescriptor: String,
        bufferSize: Int,
        isFirstInstance: Boolean,
    ): NativeResult {
        if (bufferSize <= 0) return Win32Calls.failure(ERROR_INVALID_PARAMETER)
        return memScoped {
            described(securityDescriptor) { descriptor ->
                created(path = path, descriptor = descriptor, bufferSize = bufferSize, isFirst = isFirstInstance)
            }
        }
    }

    override fun awaitClient(handle: Long): NativeResult {
        val pipe = Win32Calls.handleOf(handle)
        return Overlapped.completed(pipe) { operation -> ConnectNamedPipe(pipe, operation) }
    }

    override fun open(path: String): NativeResult {
        val flags = FILE_FLAG_OVERLAPPED or SECURITY_SQOS_PRESENT or SECURITY_IDENTIFICATION
        val access = GENERIC_READ or GENERIC_WRITE.toUInt()
        val pipe = CreateFileW(path, access, 0u, null, OPEN_EXISTING.toUInt(), flags.toUInt(), null)
        return Win32Calls.ofHandle(pipe)
    }

    override fun waitAvailable(path: String, timeoutMillis: Int): NativeResult {
        if (timeoutMillis < 0) return Win32Calls.failure(ERROR_INVALID_PARAMETER)
        return Win32Calls.ofBoolean(WaitNamedPipeW(path, timeoutMillis.toUInt()), value = 0L)
    }

    override fun read(handle: Long, target: ByteArray, offset: Int, length: Int): NativeResult {
        if (!fits(target, offset, length)) return Win32Calls.failure(ERROR_INVALID_PARAMETER)
        val pipe = Win32Calls.handleOf(handle)
        val buffer = target.takeIf { length > 0 } ?: scratch
        val start = offset.takeIf { length > 0 } ?: 0
        return buffer.usePinned { pinned ->
            Overlapped.completed(pipe) { operation ->
                ReadFile(pipe, pinned.addressOf(start), length.toUInt(), null, operation)
            }
        }
    }

    override fun write(handle: Long, source: ByteArray, offset: Int, length: Int): NativeResult {
        if (!fits(source, offset, length)) return Win32Calls.failure(ERROR_INVALID_PARAMETER)
        val pipe = Win32Calls.handleOf(handle)
        val buffer = source.takeIf { length > 0 } ?: scratch
        val start = offset.takeIf { length > 0 } ?: 0
        return buffer.usePinned { pinned ->
            Overlapped.completed(pipe) { operation ->
                WriteFile(pipe, pinned.addressOf(start), length.toUInt(), null, operation)
            }
        }
    }

    override fun cancel(handle: Long): NativeResult =
        Win32Calls.ofBoolean(CancelIoEx(Win32Calls.handleOf(handle), null), value = 0L)

    override fun close(handle: Long): NativeResult =
        Win32Calls.ofBoolean(CloseHandle(Win32Calls.handleOf(handle)), value = 0L)

    override fun clientProcessId(handle: Long): NativeResult = memScoped {
        val processId = alloc<UIntVar>()
        val isRead = GetNamedPipeClientProcessId(Win32Calls.handleOf(handle), processId.ptr)
        Win32Calls.ofBoolean(isRead, value = processId.value.toLong())
    }

    override fun serverProcessId(handle: Long): NativeResult = memScoped {
        val processId = alloc<UIntVar>()
        val isRead = GetNamedPipeServerProcessId(Win32Calls.handleOf(handle), processId.ptr)
        Win32Calls.ofBoolean(isRead, value = processId.value.toLong())
    }

    override fun processUserSid(processId: Long, target: CharArray): NativeResult =
        ProcessIdentities.userSid(processId, target)

    override fun pipeOwnerSid(handle: Long, target: CharArray): NativeResult =
        PipeOwners.ownerSid(Win32Calls.handleOf(handle), target)

    private fun MemScope.described(text: String, create: MemScope.(COpaquePointer?) -> NativeResult): NativeResult {
        val convert = Win32Calls.textToDescriptor ?: return Win32Calls.failure(ERROR_PROC_NOT_FOUND)
        val descriptor = alloc<COpaquePointerVar>()
        val isConverted = convert(text.wcstr.ptr, SDDL_REVISION, descriptor.ptr, null) != FALSE
        val described = descriptor.value.takeIf { isConverted }
        val created = described?.let { found -> create(found) } ?: Win32Calls.lastError()
        val _ = described?.let { found -> LocalFree(found) }
        return created
    }

    private fun MemScope.created(
        path: String,
        descriptor: COpaquePointer?,
        bufferSize: Int,
        isFirst: Boolean,
    ): NativeResult {
        val security = alloc<SECURITY_ATTRIBUTES>()
        security.nLength = sizeOf<SECURITY_ATTRIBUTES>().toUInt()
        security.lpSecurityDescriptor = descriptor
        security.bInheritHandle = FALSE
        val firstInstance = FILE_FLAG_FIRST_PIPE_INSTANCE.takeIf { isFirst } ?: NO_INSTANCE_FLAGS
        val openMode = PIPE_ACCESS_DUPLEX or FILE_FLAG_OVERLAPPED or firstInstance
        val pipeMode = PIPE_TYPE_BYTE or PIPE_READMODE_BYTE or PIPE_WAIT or PIPE_REJECT_REMOTE_CLIENTS
        val size = bufferSize.toUInt()
        val pipe = CreateNamedPipeW(
            path,
            openMode.toUInt(),
            pipeMode.toUInt(),
            PIPE_UNLIMITED_INSTANCES.toUInt(),
            size,
            size,
            DEFAULT_TIMEOUT,
            security.ptr,
        )
        return Win32Calls.ofHandle(pipe)
    }

    private fun fits(bytes: ByteArray, offset: Int, length: Int): Boolean =
        offset >= 0 && length >= 0 && offset <= bytes.size - length
}
