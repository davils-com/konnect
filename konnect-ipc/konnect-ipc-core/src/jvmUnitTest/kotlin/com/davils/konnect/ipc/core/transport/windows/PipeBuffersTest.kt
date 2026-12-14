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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import java.nio.ByteBuffer

private const val SMALL: Int = 4
private const val LARGE: Int = 64

class PipeBuffersTest : FunSpec({
    context("lending a buffer") {
        test("hands out a direct buffer of at least the length") {
            val buffers = PipeBuffers()

            buffers.forReading(LARGE) { buffer -> buffer.capacity() } shouldBeGreaterThanOrEqual LARGE
            buffers.forWriting(SMALL) { buffer -> buffer.isDirect } shouldBe true
        }

        test("lends the same buffer again while it is large enough") {
            val buffers = PipeBuffers()
            val first = buffers.forReading(LARGE) { buffer -> buffer }

            buffers.forReading(SMALL) { buffer -> buffer } shouldBeSameInstanceAs first
        }

        test("replaces a buffer that is too small") {
            val buffers = PipeBuffers()
            val first = buffers.forWriting(SMALL) { buffer -> buffer }

            buffers.forWriting(LARGE) { buffer -> buffer } shouldNotBeSameInstanceAs first
        }

        test("keeps reading and writing apart") {
            val buffers = PipeBuffers()
            val read = buffers.forReading(SMALL) { buffer -> buffer }

            buffers.forWriting(SMALL) { buffer -> buffer } shouldNotBeSameInstanceAs read
        }

        test("takes its buffer back when the call fails") {
            val buffers = PipeBuffers()
            val lent = mutableListOf<ByteBuffer>()

            shouldThrow<IllegalStateException> {
                buffers.forReading(SMALL) { buffer ->
                    lent += buffer
                    error("the call failed")
                }
            }
            buffers.forReading(SMALL) { buffer -> buffer } shouldBeSameInstanceAs lent.single()
        }
    }
})
