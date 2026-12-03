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

package com.davils.konnect.ipc.client

import com.davils.konnect.ipc.client.fixture.DisabledLogger
import com.davils.konnect.ipc.client.fixture.HELPER
import com.davils.konnect.ipc.client.fixture.alicePeer
import com.davils.konnect.ipc.client.fixture.malloryPeer
import com.davils.konnect.ipc.client.http.HttpLog
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.testing.ipc.TestIpc
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.lang.management.ManagementFactory
import com.sun.management.ThreadMXBean as AllocationBean

private const val WARM_UP: Int = 20_000
private const val CALLS: Int = 200_000
private const val BUDGET_BYTES: Long = 64L * 1024L
private const val RECORDS_PER_CALL: Long = 2L
private const val BOUNDED_RECORDS: Long = 3L

private fun allocatedBy(run: (Int) -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean() as AllocationBean
    val thread = Thread.currentThread().threadId()
    run(WARM_UP)
    val before = bean.getThreadAllocatedBytes(thread)
    run(CALLS)
    return bean.getThreadAllocatedBytes(thread) - before
}

private fun powersOfTwoAfter(start: Long, count: Long): Long =
    (0 until Long.SIZE_BITS - 1).count { exponent -> 1L shl exponent in start + 1..start + count }.toLong()

class LoggingCostTest : FunSpec({
    test("a disabled level costs one level check per record and allocates nothing") {
        val logger = DisabledLogger()
        val writer = LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging)
        val client = ClientLog(writer, HELPER)
        val http = HttpLog(writer)
        val connected = IpcConnectResult.Connected(TestIpc.connections(server = alicePeer).client)
        val rejected = IpcConnectResult.ServerRejected(malloryPeer)
        val run = { calls: Int ->
            repeat(calls) {
                client.attempted(connected)
                client.attempted(IpcConnectResult.NotFound)
                client.attempted(rejected)
                http.connectFailed(IpcConnectResult.TimedOut)
                http.closed(calls)
            }
        }
        val allocated = allocatedBy { calls ->
            logger.checks = 0L
            run(calls)
        }

        val bounded = BOUNDED_RECORDS * powersOfTwoAfter(start = WARM_UP.toLong(), count = CALLS.toLong())
        logger.checks shouldBe CALLS * RECORDS_PER_CALL + bounded
        allocated shouldBeLessThan BUDGET_BYTES
        writer.failureCount shouldBe 0L
    }
})
