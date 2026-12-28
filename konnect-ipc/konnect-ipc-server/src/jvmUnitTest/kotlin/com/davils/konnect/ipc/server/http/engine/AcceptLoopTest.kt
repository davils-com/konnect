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

@file:OptIn(DavilsInternal::class, ExperimentalCoroutinesApi::class)

package com.davils.konnect.ipc.server.http.engine

import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.log.IpcLogging
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.http.fixture.ScriptedEndpoint
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.testing.ipc.TestIpc
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource

private const val TOLERATED: Int = 3
private const val MANY: Int = 40
private const val FOUR_PAUSES: Long = 10L + 20L + 40L + 80L
private const val SEVEN_PAUSES: Long = 10L + 20L + 40L + 80L + 160L + 320L + 640L
private const val SECOND: Long = 1_000L
private const val GROWING: Int = 7
private const val ALL_PAUSES: Long = SEVEN_PAUSES + (MANY - GROWING) * SECOND
private val exhausted = IpcAcceptResult.Failed(IpcSystemError(code = 24L, description = "IOException"))

private fun TestScope.loopOf(endpoint: ScriptedEndpoint, accepted: MutableList<IpcConnection>): AcceptLoop = AcceptLoop(
    endpoint = endpoint,
    telemetry = EngineTelemetry(registry = null, address = SERVICE),
    log = EngineLog(LogWriter(IpcLogging.None), SERVICE),
    timeSource = testTimeSource,
    onAccepted = accepted::add,
)

class AcceptLoopTest : FunSpec({
    context("an accept that keeps failing") {
        test("is tried again with pauses that double up to a second and never given up") {
            runTest {
                val endpoint = ScriptedEndpoint()
                val accepted = mutableListOf<IpcConnection>()
                repeat(MANY) { endpoint.offer(exhausted) }
                endpoint.accepted()
                val running = launch { loopOf(endpoint, accepted).run() }

                advanceTimeBy(ALL_PAUSES)
                accepted.size shouldBe 0
                runCurrent()

                accepted.size shouldBe 1
                currentTime shouldBe ALL_PAUSES
                endpoint.shut()
                running.join()
            }
        }

        test("is unhealthy after more than three failures until a peer is accepted") {
            runTest {
                val endpoint = ScriptedEndpoint()
                val loop = loopOf(endpoint, mutableListOf())
                val running = launch { loop.run() }
                repeat(TOLERATED) { endpoint.offer(exhausted) }
                advanceTimeBy(FOUR_PAUSES - 1L)
                loop.isServing shouldBe true

                endpoint.offer(exhausted)
                runCurrent()
                loop.isServing shouldBe false

                advanceTimeBy(FOUR_PAUSES)
                endpoint.offer(IpcAcceptResult.PeerRejected(TestIpc.CLIENT))
                runCurrent()
                loop.isServing shouldBe true
                endpoint.shut()
                running.join()
                loop.isServing shouldBe true
            }
        }

        test("is healthy again once it waited for a peer for a second") {
            runTest {
                val endpoint = ScriptedEndpoint()
                val loop = loopOf(endpoint, mutableListOf())
                val running = launch { loop.run() }
                repeat(TOLERATED + 1) { endpoint.offer(exhausted) }
                advanceTimeBy(FOUR_PAUSES + SECOND - 1L)
                loop.isServing shouldBe false

                advanceTimeBy(2L)

                loop.isServing shouldBe true
                endpoint.shut()
                running.join()
            }
        }
    }

    context("a loop that was cancelled") {
        test("ends at once, also during a pause") {
            runTest {
                val endpoint = ScriptedEndpoint()
                repeat(MANY) { endpoint.offer(exhausted) }
                val running = launch { loopOf(endpoint, mutableListOf()).run() }
                advanceTimeBy(SEVEN_PAUSES + 1L)

                running.cancel()
                running.join()

                currentTime shouldBe SEVEN_PAUSES + 1L
            }
        }

        test("is not serving") {
            runTest {
                val loop = loopOf(ScriptedEndpoint(), mutableListOf())
                val running = launch { loop.run() }
                runCurrent()
                loop.isServing shouldBe true

                running.cancel()
                running.join()

                loop.isServing shouldBe false
            }
        }
    }
})
