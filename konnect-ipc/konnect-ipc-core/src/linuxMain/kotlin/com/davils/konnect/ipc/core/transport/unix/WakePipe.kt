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

@file:OptIn(ExperimentalForeignApi::class)

package com.davils.konnect.ipc.core.transport.unix

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import platform.posix.close
import platform.posix.read
import platform.posix.write

internal class WakePipe(val readEnd: Int, private val writeEnd: Int) {
    fun wake() {
        memScoped {
            val signal = allocArray<ByteVar>(1)
            val _ = write(writeEnd, signal, 1.convert())
        }
    }

    fun drain(limit: Int) {
        memScoped {
            val sink = allocArray<ByteVar>(limit)
            val _ = read(readEnd, sink, limit.convert())
        }
    }

    fun close() {
        val _ = close(readEnd)
        val _ = close(writeEnd)
    }
}
