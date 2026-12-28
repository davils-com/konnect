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

package com.davils.konnect.ipc.server.http.engine

import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.log.Occurrences
import com.davils.konnect.ipc.core.log.bounded
import com.davils.konnect.ipc.server.http.exchange.Rejection
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.telemetry.GRACE_PERIOD_KEY
import com.davils.konnect.ipc.server.telemetry.OCCURRENCES_KEY
import com.davils.konnect.ipc.server.telemetry.REJECTION_KEY
import com.davils.konnect.ipc.server.telemetry.address
import com.davils.konnect.ipc.server.telemetry.refusal
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import kotlin.time.Duration

private const val CHILD: String = "http"
private const val STARTED: String = "An HTTP engine over IPC started"
private const val BIND_FAILED: String = "An HTTP engine over IPC could not bind its IPC server and stopped"
private const val ACCEPT_FAILED: String = "An HTTP engine over IPC could not accept a connection and tries again"
private const val FORCED: String = "An HTTP engine over IPC cancelled the calls that outlived its grace period"
private const val STOPPED: String = "An HTTP engine over IPC stopped"
private const val LOST: String = "An HTTP engine over IPC lost a connection"
private const val STALLED: String = "An HTTP engine over IPC closed connections whose peer did not read its response"
private const val REJECTED: String = "An HTTP engine over IPC rejected requests it could not serve"

internal class EngineLog(private val writer: LogWriter, address: IpcAddress) {
    private val logger: Logger = writer.child(CHILD)

    private val where: String = bounded(address.toString())

    private val rejections: Occurrences = Occurrences()

    private val losses: Occurrences = Occurrences()

    private val acceptFailures: Occurrences = Occurrences()

    private val stalls: Occurrences = Occurrences()

    fun started() {
        writer.write(logger, LogLevel.Info) {
            address(where)
            STARTED
        }
    }

    fun bindFailed(result: IpcBindResult) {
        writer.write(logger, LogLevel.Error) {
            address(where)
            refusal(result)
            BIND_FAILED
        }
    }

    fun acceptFailed() {
        val occurrences = acceptFailures.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Warn) {
            address(where)
            field(name = OCCURRENCES_KEY, value = occurrences)
            ACCEPT_FAILED
        }
    }

    fun stalled() {
        val occurrences = stalls.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Info) {
            address(where)
            field(name = OCCURRENCES_KEY, value = occurrences)
            STALLED
        }
    }

    fun forced(gracePeriod: Duration) {
        writer.write(logger, LogLevel.Warn) {
            address(where)
            duration(name = GRACE_PERIOD_KEY, value = gracePeriod)
            FORCED
        }
    }

    fun stopped() {
        writer.write(logger, LogLevel.Info) {
            address(where)
            STOPPED
        }
    }

    fun lost() {
        val occurrences = losses.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Debug) {
            address(where)
            field(name = OCCURRENCES_KEY, value = occurrences)
            LOST
        }
    }

    fun rejected(rejection: Rejection) {
        val occurrences = rejections.next()
        if (occurrences == 0L) return
        writer.write(logger, LogLevel.Info) {
            address(where)
            field(name = REJECTION_KEY, value = rejection.reason)
            field(name = OCCURRENCES_KEY, value = occurrences)
            REJECTED
        }
    }
}
