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
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders

private const val FIVE: String = "5"
private const val LENGTH: Long = 5L

private fun lengths(vararg values: String): HeadersBuilder =
    HeadersBuilder().apply { appendAll(HttpHeaders.ContentLength, values.toList()) }

class ResponseLengthTest : FunSpec({
    context("the declared length") {
        test("is read once and sent once, also when it was declared twice") {
            val headers = lengths(FIVE, FIVE)

            ResponseLength.settled(headers) shouldBe LENGTH
            headers.getAll(HttpHeaders.ContentLength) shouldBe listOf(FIVE)
            ResponseLength.settled(HeadersBuilder()).shouldBeNull()
        }

        test("is dropped when the body is chunked") {
            val headers = lengths(FIVE)
            headers.append(name = HttpHeaders.TransferEncoding, value = "Chunked")

            ResponseLength.settled(headers).shouldBeNull()
            headers.contains(HttpHeaders.ContentLength) shouldBe false
        }

        test("is refused and removed when it is ambiguous or not a number") {
            val refused = listOf(
                lengths(FIVE, "6"),
                lengths(""),
                lengths("-1"),
                lengths("+5"),
                lengths("5, 5"),
                lengths("99999999999999999999"),
            )

            refused.forEach { headers ->
                shouldThrow<ResponseLengthException> { ResponseLength.settled(headers) }
                headers.contains(HttpHeaders.ContentLength) shouldBe false
            }
        }

        test("has to be the length of the body") {
            val headers = lengths(FIVE)

            ResponseLength.checked(headers = headers, declared = LENGTH, actual = LENGTH)
            ResponseLength.checked(headers = headers, declared = null, actual = 1L)
            shouldThrow<ResponseLengthException> {
                ResponseLength.checked(headers = headers, declared = LENGTH, actual = 1L)
            }
            headers.contains(HttpHeaders.ContentLength) shouldBe false
        }
    }
})
