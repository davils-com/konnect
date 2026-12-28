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

package com.davils.konnect.ipc.client.http

import com.davils.konnect.ipc.client.fixture.hostileText
import com.davils.konnect.ipc.client.fixture.shouldNotEcho
import com.davils.konnect.ipc.client.http.fixture.LINE_END
import com.davils.konnect.ipc.client.http.fixture.answering
import com.davils.konnect.ipc.client.http.fixture.refusalOf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.property.checkAll
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.request
import io.ktor.http.HttpMethod
import io.ktor.http.encodedPath

private const val CASES: Int = 200
private const val PARTS: Int = 3
private const val URL: String = "http://docker/"
private const val INJECTED: String = "a HTTP/1.1${LINE_END}Injected: 1"
private const val REFUSED: String = "The method or the address of the request holds a space or a control character"

private suspend fun lineOf(url: String, block: HttpRequestBuilder.() -> Unit = {}): String {
    val channel = answering()
    channel.client().use { client -> client.request(url, block) }
    return channel.sent.substringBefore(LINE_END)
}

private suspend fun outcomeOf(block: HttpRequestBuilder.() -> Unit): Result<String> = try {
    Result.success(lineOf(URL, block))
} catch (failure: IllegalArgumentException) {
    Result.failure(failure)
}

class IpcHttpRequestLineTest : FunSpec({
    context("the first line of a request") {
        test("holds the method and the encoded address") {
            lineOf("http://docker/a b?q=1") shouldBe "GET /a%20b?q=1 HTTP/1.1"
            lineOf(URL) { url.parameters.append(name = "q", value = "a b$LINE_END") } shouldBe
                "GET /?q=a+b%0D%0A HTTP/1.1"
            lineOf(URL) { method = HttpMethod("PROPFIND") } shouldBe "PROPFIND / HTTP/1.1"
        }

        test("asks for the root when the address names no path") {
            lineOf("http://docker") shouldBe "GET / HTTP/1.1"
            lineOf("http://docker:8080#part") shouldBe "GET / HTTP/1.1"
        }

        test("keeps the whole query when the address names no path") {
            lineOf("http://docker?q=a/b") shouldBe "GET /?q=a/b HTTP/1.1"
            lineOf("http://docker?q=1") shouldBe "GET /?q=1 HTTP/1.1"
        }

        test("holds text beyond ASCII in a query as it was given") {
            lineOf("http://docker/?q=\u00F6") shouldBe "GET /?q=\u00F6 HTTP/1.1"
        }
    }

    context("a request whose first line would break") {
        test("in the query of its address is refused before anything is sent") {
            refusalOf("http://docker/?q=$INJECTED") shouldBe (REFUSED to "")
            refusalOf("http://docker?q=$INJECTED") shouldBe (REFUSED to "")
            refusalOf(URL) { url.encodedParameters.append(name = "q", value = INJECTED) } shouldBe (REFUSED to "")
        }

        test("in its encoded path is refused before anything is sent") {
            refusalOf(URL) { url.encodedPath = "/$INJECTED" } shouldBe (REFUSED to "")
        }

        test("in its method is refused before anything is sent") {
            refusalOf(URL) { method = HttpMethod("GET /$INJECTED") } shouldBe (REFUSED to "")
        }

        test("at any space or control character is refused before anything is sent") {
            listOf(" ", "\r", "\n", "\t", "\u0000", "\u007F").forEach { character ->
                refusalOf(URL) { url.encodedPath = "/a${character}b" } shouldBe (REFUSED to "")
            }
        }

        test("with hostile text is refused without being quoted or sent as one line of three parts") {
            checkAll(CASES, hostileText) { text ->
                val blocks = listOf<HttpRequestBuilder.() -> Unit>(
                    { url.encodedPath = "/$text" },
                    { url.encodedParameters.append(name = "q", value = text) },
                    { method = HttpMethod("GET$text") },
                )
                blocks.forEach { block ->
                    val outcome = outcomeOf(block)
                    outcome.exceptionOrNull()?.message.shouldNotEcho(text)
                    outcome.onSuccess { line -> line.split(" ") shouldHaveSize PARTS }
                }
            }
        }
    }
})
