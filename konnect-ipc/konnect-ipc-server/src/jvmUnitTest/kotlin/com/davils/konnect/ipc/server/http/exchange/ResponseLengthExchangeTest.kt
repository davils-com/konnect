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

package com.davils.konnect.ipc.server.http.exchange

import com.davils.kollect.core.meterRegistry
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.fixture.sumOf
import com.davils.konnect.ipc.server.http.exchange.fixture.get
import com.davils.konnect.ipc.server.http.exchange.fixture.hollow
import com.davils.konnect.ipc.server.http.exchange.fixture.lines
import com.davils.konnect.ipc.server.http.exchange.fixture.request
import com.davils.konnect.ipc.server.http.fixture.ScriptedEndpoint
import com.davils.konnect.ipc.server.http.fixture.served
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldNotContain
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.utils.io.writeStringUtf8

private const val BODY: String = "hello"
private const val FIVE: Long = 5L
private const val EXACT: String = "/exact"
private const val HOLLOW: String = "/hollow"
private val smuggled: String = lines("HTTP/1.1 200 OK", "Content-Length: 0", "", "")
private val address: Pair<String, String> = "address" to SERVICE.toString()

private fun Routing.lengths() {
    get(EXACT) { call.respondBytesWriter(contentLength = FIVE) { writeStringUtf8(BODY) } }
    get("/long") { call.respondBytesWriter(contentLength = FIVE) { writeStringUtf8(BODY + smuggled) } }
    get("/short") { call.respondBytesWriter(contentLength = FIVE) { writeStringUtf8("hi") } }
    get("/conflict") {
        call.response.header(name = HttpHeaders.ContentLength, value = "1")
        call.respondBytes(BODY.encodeToByteArray(), ContentType.Text.Plain)
    }
    get(HOLLOW) { call.respond(hollow) }
    head(HOLLOW) { call.respond(hollow) }
}

class ResponseLengthExchangeTest : FunSpec({
    context("a response") {
        test("of exactly its length keeps the connection") {
            served(routes = { lengths() }) { running ->
                val client = running.connect()

                client.exchange(get(EXACT)).body shouldBe BODY
                client.exchange(get(EXACT)).body shouldBe BODY
            }
        }

        test("that is longer than its length never sends the rest and closes the connection") {
            val registry = meterRegistry {}
            val endpoint = ScriptedEndpoint(telemetry = ipcTelemetry { meters(registry) })
            served(endpoint = endpoint, routes = { lengths() }) { running ->
                val client = running.connect()

                client.send(get("/long") + get(EXACT))

                val answer = client.rest()
                answer shouldEndWith lines("", "", BODY)
                answer shouldNotContain smuggled
                registry.sumOf("konnect.ipc.http_server.failures", address, "reason" to "response_length") shouldBe 1.0
            }
        }

        test("that is shorter than its length closes the connection instead of answering the next request in it") {
            served(routes = { lengths() }) { running ->
                val client = running.connect()

                client.send(get("/short") + get(EXACT))

                client.rest() shouldEndWith lines("", "", "hi")
            }
        }

        test("whose lengths contradict each other or its body is answered with a server error") {
            served(routes = { lengths() }) { running ->
                listOf("/conflict", HOLLOW).forEach { path ->
                    val client = running.connect()

                    val response = client.exchange(get(path))

                    response.status shouldBe HttpStatusCode.InternalServerError.value
                    response.headers["connection"] shouldBe "close"
                    client.rest() shouldBe ""
                }
            }
        }

        test("to a head request names a length without a body and keeps the connection") {
            served(routes = { lengths() }) { running ->
                val client = running.connect()

                val answer = client.exchange(request("HEAD $HOLLOW HTTP/1.1"), isHead = true)

                answer.headers["content-length"] shouldContain "5"
                client.exchange(get(EXACT)).body shouldBe BODY
            }
        }
    }
})
