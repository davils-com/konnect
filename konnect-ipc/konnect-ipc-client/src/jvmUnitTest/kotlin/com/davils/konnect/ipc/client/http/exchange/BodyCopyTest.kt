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

package com.davils.konnect.ipc.client.http.exchange

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.toByteArray
import io.ktor.utils.io.writeStringUtf8
import java.io.IOException

private const val BROKEN: String = "broken"
private const val WAIT: Long = 1_000L

private suspend fun filled(): ByteChannel {
    val input = ByteChannel()
    input.writeStringUtf8("body")
    input.flush()
    return input
}

private suspend fun failureOf(input: ByteChannel, timeoutMillis: Long?): String? {
    val timed = TimedInput.of(input, timeoutMillis) { IOException("timed out") }
    return shouldThrow<IOException> { BodyCopy.untilClose(input = timed, output = ByteChannel()) }.message
}

class BodyCopyTest : FunSpec({
    context("a body that ends with its connection") {
        test("is complete when the connection was closed") {
            val input = filled()
            input.flushAndClose()
            val output = ByteChannel()

            BodyCopy.untilClose(input, output)
            output.flushAndClose()

            output.toByteArray().decodeToString() shouldBe "body"
        }

        test("is empty when the connection was closed at once") {
            val input = ByteChannel()
            input.flushAndClose()
            val output = ByteChannel()

            BodyCopy.untilClose(input, output)
            output.flushAndClose()

            output.toByteArray().size shouldBe 0
        }

        test("fails when the connection failed before it was copied, with and without a timeout") {
            listOf(null, WAIT).forEach { timeout ->
                val input = filled()
                input.cancel(IOException(BROKEN))

                failureOf(input, timeout) shouldBe BROKEN
            }
        }
    }
})
