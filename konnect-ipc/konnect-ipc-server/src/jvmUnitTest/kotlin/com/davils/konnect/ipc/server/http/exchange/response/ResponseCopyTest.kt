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

package com.davils.konnect.ipc.server.http.exchange.response

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.readString

private const val BODY: String = "hello"
private const val SHORT: Long = 2L
private const val CRLF: String = "\r\n"

private suspend fun copied(framing: ResponseFraming, length: Long? = BODY.length.toLong()): String {
    val output = ByteChannel()
    ResponseCopy.copy(framing = framing, length = length, body = ByteReadChannel(BODY), output = output)
    output.flushAndClose()
    return output.readBuffer().use { buffer -> buffer.readString() }
}

class ResponseCopyTest : FunSpec({
    context("copying the body of a response") {
        test("writes it as it is with a fixed length or until the connection closes") {
            copied(ResponseFraming.Fixed) shouldBe BODY
            copied(ResponseFraming.UntilClose) shouldBe BODY
        }

        test("writes it in chunks with chunked framing") {
            copied(ResponseFraming.Chunked) shouldBe "5$CRLF$BODY${CRLF}0$CRLF$CRLF"
        }

        test("fails when the body is shorter or longer than its length and never writes beyond it") {
            val output = ByteChannel()

            shouldThrow<ResponseLengthException> { copied(ResponseFraming.Fixed, length = BODY.length + 1L) }
            shouldThrow<ResponseLengthException> {
                ResponseCopy.copy(
                    framing = ResponseFraming.Fixed,
                    length = SHORT,
                    body = ByteReadChannel(BODY),
                    output = output,
                )
            }
            output.flushAndClose()
            output.readBuffer().use { buffer -> buffer.readString() } shouldBe BODY.take(SHORT.toInt())
        }

        test("writes nothing when the body is discarded") {
            copied(ResponseFraming.Discarded) shouldBe ""
        }
    }
})
