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

package com.davils.konnect.ipc.server.http

import com.davils.konnect.ipc.server.fixture.isUnix
import com.davils.konnect.ipc.server.fixture.socketAddress
import com.davils.konnect.ipc.server.http.fixture.RawSocket
import com.davils.konnect.ipc.server.http.fixture.http
import com.davils.konnect.ipc.server.http.fixture.served
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.string.shouldEndWith
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.coroutines.runInterruptible
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTimedValue

private const val HOST: String = "Host: konnect"
private const val CLOSE: String = "Connection: close"
private const val TIMEOUT: Int = 300
private const val LARGE: Int = 8 * 1024 * 1024
private const val PART: Int = 256 * 1024
private const val PAUSE: Long = 25L

private fun Routing.sizes() {
    get("/large") { call.respondBytes(ByteArray(LARGE)) }
    get("/ping") { call.respondText("pong") }
}

class IpcHttpServerStallTest : FunSpec({
    context("a peer that sends a request and never reads the answer").config(enabledIf = { isUnix }) {
        test("frees its slot after the write timeout, so other peers are served again") {
            val address = socketAddress()
            served(
                address = address,
                routes = { sizes() },
                configure = { responseWriteTimeout = TIMEOUT.milliseconds },
                maxConnections = 1,
            ) { threads ->
                RawSocket(address.path).use { stalled ->
                    stalled.send(http("GET /large HTTP/1.1", HOST, "", ""))

                    RawSocket(address.path).use { socket ->
                        socket.send(http("GET /ping HTTP/1.1", HOST, CLOSE, "", ""))

                        runInterruptible(threads) { socket.rest() } shouldEndWith "pong"
                    }
                }
            }
        }
    }

    context("a peer that reads slowly").config(enabledIf = { isUnix }) {
        test("receives a response that takes longer than the write timeout") {
            val address = socketAddress()
            served(
                address = address,
                routes = { sizes() },
                configure = { responseWriteTimeout = TIMEOUT.milliseconds },
            ) { threads ->
                RawSocket(address.path).use { socket ->
                    socket.send(http("GET /large HTTP/1.1", HOST, CLOSE, "", ""))

                    val [received, time] = measureTimedValue {
                        runInterruptible(threads) { socket.drained(PART, PAUSE) }
                    }

                    received shouldBeGreaterThan LARGE.toLong()
                    time.inWholeMilliseconds shouldBeGreaterThan TIMEOUT.toLong()
                }
            }
        }
    }
})
