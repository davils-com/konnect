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

package com.davils.konnect.ipc.client.http

import com.davils.kheck.api.LogLevel
import com.davils.kheck.api.Logger
import com.davils.konnect.ipc.client.IpcClient
import com.davils.konnect.ipc.client.IpcConnectResult
import com.davils.konnect.ipc.client.IpcConnector
import com.davils.konnect.ipc.client.builder.IpcClientBuilder
import com.davils.konnect.ipc.client.fixture.HELPER
import com.davils.konnect.ipc.client.fixture.RecordingLogger
import com.davils.konnect.ipc.client.fixture.ScriptedTransport
import com.davils.konnect.ipc.client.transport.ConnectOutcome
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.request.get

private const val CONNECT_FAILED: String = "An HTTP engine over IPC could not connect to its server"
private const val CLOSED: String = "An HTTP engine over IPC was closed with its idle connections"
private const val OCCURRENCES_KEY: String = "konnect.ipc.occurrences"
private const val REQUESTS: Int = 5
private const val TARGET: String = "http://helper/ping"
private const val FOURTH: Long = 4L

private fun refusingClient(logger: Logger): IpcClient {
    val builder = IpcClientBuilder()
    builder.address = HELPER
    builder.telemetry = ipcTelemetry { logging { this.logger = logger } }
    builder.connectRetry = null
    val transport = ScriptedTransport(connecting = { ConnectOutcome.Refused(IpcConnectResult.NotFound) })
    return IpcClient(builder.build(), transport)
}

private fun clientOf(connector: IpcConnector): HttpClient = HttpClient(IpcHttp) {
    engine { this.connector = connector }
}

private suspend fun failedOn(http: HttpClient) {
    shouldThrow<IpcHttpConnectException> { http.get(TARGET) }
}

class IpcHttpEngineLoggingTest : FunSpec({
    context("a connect that failed") {
        test("is written at the first, second and fourth failure in a row") {
            val logger = RecordingLogger()
            clientOf(refusingClient(logger)).use { http -> repeat(REQUESTS) { failedOn(http) } }

            val records = logger.of(CONNECT_FAILED)
            records.map { record -> record.number(OCCURRENCES_KEY) } shouldBe listOf(1L, 2L, FOURTH)
            records.first().level shouldBe LogLevel.Warn
            records.first().logger shouldBe "app.http"
            records.first().text("konnect.ipc.outcome") shouldBe "not_found"
        }

        test("is counted again from the first once a connect succeeded") {
            val logger = RecordingLogger()
            val log = HttpLog(LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging))

            log.connectFailed(IpcConnectResult.NotFound)
            log.connectFailed(IpcConnectResult.NotFound)
            log.connected()
            log.connectFailed(IpcConnectResult.TimedOut)

            logger.of(CONNECT_FAILED).map { record -> record.number(OCCURRENCES_KEY) } shouldBe listOf(1L, 2L, 1L)
        }
    }

    context("closing") {
        test("is written with the number of idle connections it closed") {
            val logger = RecordingLogger()
            clientOf(refusingClient(logger)).use { http -> http.engine.shouldBeInstanceOf<IpcHttpEngine>() }

            val record = logger.single(CLOSED)
            record.level shouldBe LogLevel.Debug
            record.number("konnect.ipc.http.idle_closed") shouldBe 0L
        }
    }

    context("a connector that is no IPC client") {
        test("leaves the engine without logging") {
            val engine = clientOf { IpcConnectResult.NotFound }.use { http ->
                failedOn(http)
                http.engine as IpcHttpEngine
            }

            engine.loggingFailures shouldBe 0L
        }
    }
})
