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

package com.davils.konnect.ipc.server.http.engine

import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.server.http.endpoint.IpcEndpoint
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import kotlinx.coroutines.delay
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val TOLERATED_FAILURES: Int = 3
private const val MAX_DOUBLINGS: Int = 7
private val firstPause: Duration = 10.milliseconds
private val longestPause: Duration = 1.seconds
private val probation: Duration = 1.seconds

@OptIn(ExperimentalAtomicApi::class)
internal class AcceptLoop(
    private val endpoint: IpcEndpoint,
    private val telemetry: EngineTelemetry,
    private val log: EngineLog,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val onAccepted: (IpcConnection) -> Unit,
) {
    private val failures = AtomicInt(0)
    private val waitingSince = AtomicReference<ComparableTimeMark?>(null)
    private val broken = AtomicBoolean(false)

    val isServing: Boolean
        get() {
            if (broken.load()) return false
            val waited = waitingSince.load()?.elapsedNow() ?: Duration.ZERO
            return failures.load() <= TOLERATED_FAILURES || waited >= probation
        }

    suspend fun run() {
        var isEnded = false
        try {
            accepting()
            isEnded = true
        } finally {
            if (!isEnded) broken.store(true)
        }
    }

    private suspend fun accepting() {
        var result = next()
        while (result != IpcAcceptResult.NotListening) {
            handled(result)
            result = next()
        }
    }

    private suspend fun next(): IpcAcceptResult {
        waitingSince.store(timeSource.markNow())
        val result = endpoint.accept()
        waitingSince.store(null)
        return result
    }

    private suspend fun handled(result: IpcAcceptResult) {
        when (result) {
            is IpcAcceptResult.Accepted -> accepted(result.connection)
            is IpcAcceptResult.Failed -> failed()
            is IpcAcceptResult.PeerRejected, IpcAcceptResult.NotListening -> failures.store(0)
        }
    }

    private fun accepted(connection: IpcConnection) {
        failures.store(0)
        onAccepted(connection)
    }

    private suspend fun failed() {
        val count = failures.incrementAndFetch()
        telemetry.acceptFailed()
        log.acceptFailed()
        delay(pauseAfter(count))
    }

    private fun pauseAfter(count: Int): Duration {
        val doublings = (count - 1).coerceAtMost(MAX_DOUBLINGS)
        return (firstPause * (1 shl doublings)).coerceAtMost(longestPause)
    }
}
