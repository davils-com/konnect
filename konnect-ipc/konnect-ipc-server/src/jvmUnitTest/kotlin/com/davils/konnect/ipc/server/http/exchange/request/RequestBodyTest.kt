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

package com.davils.konnect.ipc.server.http.exchange.request

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.io.readString
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val LIMIT: Long = 4
private const val BODY: String = "abcd"
private const val CRLF: String = "\r\n"

private suspend fun bodyOf(text: String, framing: BodyFraming): Pair<RequestBody, Throwable> = supervisorScope {
    val body = started(scope = this, input = ByteReadChannel(text), framing = framing)
    val failure = shouldThrowAny { body.channel.readBuffer().use { buffer -> buffer.readString() } }
    body to failure
}

private fun started(scope: CoroutineScope, input: ByteReadChannel, framing: BodyFraming): RequestBody =
    RequestBody.start(framing = framing, input = input, scope = scope, limit = LIMIT, timeout = 5.seconds)

private fun Throwable.isCausedBy(type: Class<out Throwable>): Boolean =
    generateSequence(this) { failure -> failure.cause }.any { failure -> type.isInstance(failure) }

class RequestBodyTest : FunSpec({
    context("a body of a declared length") {
        test("hands on exactly its bytes") {
            supervisorScope {
                val body = started(scope = this, input = ByteReadChannel(BODY), framing = BodyFraming.Length(LIMIT))

                body.channel.readBuffer().use { buffer -> buffer.readString() } shouldBe BODY
                body.finish().shouldBeTrue()
            }
        }

        test("is malformed when it ends early") {
            val [body, failure] = bodyOf(text = "ab", framing = BodyFraming.Length(LIMIT))

            failure.isCausedBy(MalformedBody::class.java).shouldBeTrue()
            body.finish().shouldBeFalse()
        }

        test("times out when its bytes do not arrive") {
            supervisorScope {
                val body = RequestBody.start(
                    framing = BodyFraming.Length(LIMIT),
                    input = ByteChannel(),
                    scope = this,
                    limit = LIMIT,
                    timeout = 10.milliseconds,
                )

                shouldThrowAny { body.channel.readBuffer().use { buffer -> buffer.size } }
                body.isTimedOut.shouldBeTrue()
            }
        }
    }

    context("a chunked body") {
        test("is too large past the limit and keeps that reason") {
            val [body, failure] = bodyOf(text = "6${CRLF}abcdef${CRLF}0$CRLF$CRLF", framing = BodyFraming.Chunked)

            failure.isCausedBy(PayloadTooLargeException::class.java).shouldBeTrue()
            failure.isCausedBy(MalformedBody::class.java).shouldBeFalse()
            body.finish().shouldBeFalse()
        }

        test("is malformed when its framing is broken") {
            val [body, failure] = bodyOf(text = "zz${CRLF}ab$CRLF", framing = BodyFraming.Chunked)

            failure.isCausedBy(MalformedBody::class.java).shouldBeTrue()
            body.finish().shouldBeFalse()
        }
    }
})
