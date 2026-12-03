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
import com.davils.konnect.ipc.client.outcome
import com.davils.konnect.ipc.core.log.IpcLogging
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.log.Occurrences
import com.davils.kore.core.annotation.DavilsInternal

private const val CHILD: String = "http"
private const val CONNECT_FAILED: String = "An HTTP engine over IPC could not connect to its server"
private const val CLOSED: String = "An HTTP engine over IPC was closed with its idle connections"
private const val OUTCOME_KEY: String = "konnect.ipc.outcome"
private const val OCCURRENCES_KEY: String = "konnect.ipc.occurrences"
private const val IDLE_KEY: String = "konnect.ipc.http.idle_closed"

internal class HttpLog(private val writer: LogWriter) {
    private val logger: Logger = writer.child(CHILD)

    private val failures: Occurrences = Occurrences()

    fun connected() {
        failures.reset()
    }

    fun connectFailed(result: IpcConnectResult) {
        val occurrences = failures.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Warn) {
            field(name = OUTCOME_KEY, value = result.outcome)
            field(name = OCCURRENCES_KEY, value = occurrences)
            CONNECT_FAILED
        }
    }

    fun closed(idle: Int) {
        writer.write(logger, LogLevel.Debug) {
            field(name = IDLE_KEY, value = idle)
            CLOSED
        }
    }

    companion object {
        fun loggingOf(connector: IpcConnector): IpcLogging {
            val client = connector as? IpcClient ?: return IpcLogging.None
            val telemetry = client.configuration.telemetry
            return telemetry.logging
        }
    }
}
