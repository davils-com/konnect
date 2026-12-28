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

import com.davils.konnect.ipc.client.http.fixture.LINE_END
import com.davils.konnect.ipc.client.http.fixture.answering
import com.davils.konnect.ipc.client.http.fixture.refusalOf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

private const val HOST_LINE: String = "Host:"
private const val OTHER: String = "other.example:1"
private const val URL: String = "http://docker:8080/"

private suspend fun hostsOf(url: String, block: HttpRequestBuilder.() -> Unit = {}): List<String> {
    val channel = answering()
    channel.client().use { client -> client.get(url, block) }
    val lines = channel.sent.split(LINE_END)
    return lines.filter { line -> line.startsWith(HOST_LINE, ignoreCase = true) }
}

class IpcHttpHostTest : FunSpec({
    context("the host of a request") {
        test("names no port when the address names none or the one of its scheme") {
            listOf("http://docker/", "http://docker:80/", "https://docker/", "https://docker:443/").forEach { url ->
                hostsOf(url) shouldBe listOf("Host: docker")
            }
        }

        test("names every other port") {
            hostsOf(URL) shouldBe listOf("Host: docker:8080")
            hostsOf("http://docker:443/") shouldBe listOf("Host: docker:443")
            hostsOf("https://docker:80/") shouldBe listOf("Host: docker:80")
            hostsOf("http://[::1]:8080/") shouldBe listOf("Host: [::1]:8080")
        }

        test("is the one the caller set, sent once") {
            hostsOf(URL) { header(key = HttpHeaders.Host, value = OTHER) } shouldBe listOf("Host: $OTHER")
            hostsOf(URL) { header(key = "host", value = OTHER) } shouldBe listOf("Host: $OTHER")
        }

        test("set more than once is refused before anything is sent") {
            val refusal = refusalOf(URL) {
                header(key = HttpHeaders.Host, value = OTHER)
                header(key = HttpHeaders.Host, value = "docker")
            }

            refusal shouldBe ("The request names more than one host" to "")
        }

        test("with a line break is refused before anything is sent") {
            val refusal = refusalOf(URL) { url.host = "docker${LINE_END}Injected: 1" }

            refusal shouldBe ("A header of the request holds a line break" to "")
        }
    }
})
