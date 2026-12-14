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

package com.davils.konnect.ipc.core.transport.windows

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

internal class PipeBuffers {
    private val reading: AtomicReference<ByteBuffer?> = AtomicReference(null)
    private val writing: AtomicReference<ByteBuffer?> = AtomicReference(null)

    fun <T> forReading(length: Int, call: (ByteBuffer) -> T): T = lent(reading, length, call)

    fun <T> forWriting(length: Int, call: (ByteBuffer) -> T): T = lent(writing, length, call)

    private fun <T> lent(slot: AtomicReference<ByteBuffer?>, length: Int, call: (ByteBuffer) -> T): T {
        val cached = slot.getAndSet(null)
        val buffer = cached?.takeIf { candidate -> candidate.capacity() >= length } ?: ByteBuffer.allocateDirect(length)
        try {
            return call(buffer)
        } finally {
            slot.set(buffer)
        }
    }
}
