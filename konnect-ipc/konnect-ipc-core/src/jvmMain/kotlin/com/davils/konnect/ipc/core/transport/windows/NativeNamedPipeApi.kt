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

package com.davils.konnect.ipc.core.transport.windows

import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.transport.NativeResult
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

private const val BYTES_PER_CHARACTER: Int = 2
private const val MINIMUM_LENGTH: Int = 1

@DavilsPlatformBinding
internal object NativeNamedPipeApi : NamedPipeApi {
    private val buffers: ConcurrentHashMap<Long, PipeBuffers> = ConcurrentHashMap()

    override fun createServer(
        path: String,
        securityDescriptor: String,
        bufferSize: Int,
        isFirstInstance: Boolean,
    ): NativeResult = NativeResult.fromEncoded(
        NamedPipeNative.createServer(
            path = path,
            securityDescriptor = securityDescriptor,
            bufferSize = bufferSize,
            isFirstInstance = isFirstInstance,
        ),
    )

    override fun awaitClient(handle: Long): NativeResult = NativeResult.fromEncoded(NamedPipeNative.awaitClient(handle))

    override fun open(path: String): NativeResult = NativeResult.fromEncoded(NamedPipeNative.open(path))

    override fun waitAvailable(path: String, timeoutMillis: Int): NativeResult =
        NativeResult.fromEncoded(NamedPipeNative.waitAvailable(path, timeoutMillis))

    override fun read(handle: Long, target: ByteArray, offset: Int, length: Int): NativeResult {
        val lent = buffersOf(handle)
        return lent.forReading(maxOf(a = length, b = MINIMUM_LENGTH)) { buffer ->
            val result = NativeResult.fromEncoded(NamedPipeNative.read(handle, buffer, length))
            copied(result = result, buffer = buffer, target = target, offset = offset, length = length)
        }
    }

    override fun write(handle: Long, source: ByteArray, offset: Int, length: Int): NativeResult {
        val lent = buffersOf(handle)
        return lent.forWriting(maxOf(a = length, b = MINIMUM_LENGTH)) { buffer ->
            buffer.put(0, source, offset, length)
            NativeResult.fromEncoded(NamedPipeNative.write(handle, buffer, length))
        }
    }

    override fun cancel(handle: Long): NativeResult = NativeResult.fromEncoded(NamedPipeNative.cancel(handle))

    override fun close(handle: Long): NativeResult {
        buffers.remove(handle)
        return NativeResult.fromEncoded(NamedPipeNative.close(handle))
    }

    override fun clientProcessId(handle: Long): NativeResult =
        NativeResult.fromEncoded(NamedPipeNative.clientProcessId(handle))

    override fun serverProcessId(handle: Long): NativeResult =
        NativeResult.fromEncoded(NamedPipeNative.serverProcessId(handle))

    override fun processUserSid(processId: Long, target: CharArray): NativeResult =
        sidInto(target) { buffer -> NamedPipeNative.processUserSid(processId, buffer) }

    override fun pipeOwnerSid(handle: Long, target: CharArray): NativeResult =
        sidInto(target) { buffer -> NamedPipeNative.pipeOwnerSid(handle, buffer) }

    private fun sidInto(target: CharArray, read: (ByteBuffer) -> Long): NativeResult {
        val buffer = ByteBuffer.allocateDirect(Limits.MAX_SID_LENGTH * BYTES_PER_CHARACTER)
        val result = NativeResult.fromEncoded(read(buffer))
        if (!result.isSuccess || result.value !in 1..minOf(a = target.size, b = Limits.MAX_SID_LENGTH)) return result
        val characters = buffer.order(ByteOrder.LITTLE_ENDIAN).asCharBuffer()
        characters.get(0, target, 0, result.value.toInt())
        return result
    }

    private fun buffersOf(handle: Long): PipeBuffers = buffers.computeIfAbsent(handle) { PipeBuffers() }

    private fun copied(
        result: NativeResult,
        buffer: ByteBuffer,
        target: ByteArray,
        offset: Int,
        length: Int,
    ): NativeResult {
        if (!result.isSuccess) return result
        val count = minOf(a = result.value, b = length.toLong()).toInt()
        buffer.get(0, target, offset, count)
        return result
    }
}
