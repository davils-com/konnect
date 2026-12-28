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

package com.davils.konnect.ipc.server.http.connection

import com.davils.kollect.core.meterRegistry
import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.core.transport.IpcChannelRead
import com.davils.konnect.ipc.server.fixture.RecordingLogger
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.fixture.sumOf
import com.davils.konnect.ipc.server.http.exchange.fixture.Greeting
import com.davils.konnect.ipc.server.http.exchange.fixture.get
import com.davils.konnect.ipc.server.http.fixture.ScriptedEndpoint
import com.davils.konnect.ipc.server.http.fixture.served
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.testing.ipc.ScriptedChannel
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

private const val STALLED: String = "An HTTP engine over IPC closed connections whose peer did not read its response"
private const val LOST: String = "An HTTP engine over IPC lost a connection"
private const val HELLO: String = "/hello"
private const val TIMEOUT: Int = 50
private const val WAIT: Int = 5
private const val LONGER: Int = 200
private const val BUFFER: Int = 1024
private val address: Pair<String, String> = "address" to SERVICE.toString()

private fun unread(path: String): ScriptedChannel {
    val bytes = get(path, "Connection: Upgrade", "Upgrade: greeting").encodeToByteArray()
    return ScriptedChannel(reads = listOf(IpcChannelRead.Read(bytes.size)), writeResult = null, data = bytes)
}

class WriteTimeoutTest : FunSpec({
    context("a peer that does not take its response") {
        test("loses its connection after the write timeout, which is counted and written as information") {
            val registry = meterRegistry {}
            val logger = RecordingLogger()
            val telemetry = ipcTelemetry {
                meters(registry)
                logging { this.logger = logger }
            }
            val channel = unread(HELLO)
            served(
                endpoint = ScriptedEndpoint(telemetry = telemetry),
                configure = { responseWriteTimeout = TIMEOUT.milliseconds },
                routes = { get(HELLO) { call.respondText("hello") } },
            ) { running ->
                running.endpoint.offer(IpcAcceptResult.Accepted(IpcConnection(channel, bufferSize = BUFFER)))
                while (logger.of(STALLED).isEmpty()) delay(WAIT.milliseconds)
            }

            (channel.closes > 0) shouldBe true
            val record = logger.single(STALLED)
            record.level shouldBe LogLevel.Info
            record.number("konnect.ipc.occurrences") shouldBe 1L
            registry.sumOf("konnect.ipc.http_server.failures", address, "reason" to "write_timeout") shouldBe 1.0
            logger.of(LOST) shouldBe emptyList()
        }

        test("does not lose it while the application writes nothing") {
            served(
                configure = { responseWriteTimeout = TIMEOUT.milliseconds },
                routes = {
                    get(HELLO) {
                        delay(LONGER.milliseconds)
                        call.respondText("late")
                    }
                },
            ) { running ->
                running.connect().exchange(get(HELLO)).body shouldBe "late"
            }
        }
    }

    context("an upgraded connection") {
        test("has no write timeout") {
            val heard = CompletableDeferred<String?>()
            served(
                configure = { responseWriteTimeout = TIMEOUT.milliseconds },
                routes = { get(HELLO) { call.respond(Greeting(heard)) } },
            ) { running ->
                val client = running.connect()

                client.exchange(get(HELLO, "Connection: Upgrade", "Upgrade: greeting"), isHead = true)
                delay(LONGER.milliseconds)
                client.send("hello\n")

                heard.await() shouldBe "hello"
            }
        }
    }
})
