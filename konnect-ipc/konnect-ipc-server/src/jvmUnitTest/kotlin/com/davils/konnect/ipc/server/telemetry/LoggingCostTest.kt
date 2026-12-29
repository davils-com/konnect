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

package com.davils.konnect.ipc.server.telemetry

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.PathStyle
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.server.fixture.DisabledLogger
import com.davils.konnect.ipc.server.fixture.HELPER
import com.davils.konnect.ipc.server.fixture.malloryPeer
import com.davils.konnect.ipc.server.http.engine.EngineLog
import com.davils.konnect.ipc.server.http.exchange.Rejection
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.konnect.testing.ipc.TestIpc
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.io.IOException
import java.lang.management.ManagementFactory
import kotlin.time.Duration.Companion.milliseconds
import com.sun.management.ThreadMXBean as AllocationBean

private const val WARM_UP: Int = 20_000
private const val LIMIT: Int = 64
private const val CALLS: Int = 200_000
private const val BUDGET_BYTES: Long = 64L * 1024L
private const val RECORDS_PER_CALL: Long = 13L
private const val BOUNDED_RECORDS: Long = 6L

private fun allocatedBy(run: (Int) -> Unit): Long {
    val bean = ManagementFactory.getThreadMXBean() as AllocationBean
    val thread = Thread.currentThread().threadId()
    run(WARM_UP)
    val before = bean.getThreadAllocatedBytes(thread)
    run(CALLS)
    return bean.getThreadAllocatedBytes(thread) - before
}

private fun powersOfTwoInCalls(): Long {
    val first = WARM_UP + 1L
    val last = WARM_UP.toLong() + CALLS
    return (0 until Long.SIZE_BITS - 1).count { exponent -> 1L shl exponent in first..last }.toLong()
}

class LoggingCostTest : FunSpec({
    test("a disabled level costs one level check per record and allocates nothing, also for held records") {
        val logger = DisabledLogger()
        val writer = LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging)
        val server = ServerLog(writer, HELPER)
        val held = HeldLog(server)
        val engine = EngineLog(writer, HELPER)
        val accepted = IpcAcceptResult.Accepted(TestIpc.connections().server)
        val rejected = IpcAcceptResult.PeerRejected(malloryPeer)
        val refused = IpcBindResult.Failed(IpcSystemError(code = 1L, description = "IOException"))
        val path = FilePath.parse("/run/helper.sock", PathStyle.Posix)
        val cause = IOException("failed")
        val grace = 1.milliseconds
        val run = { calls: Int ->
            repeat(calls) {
                server.bound(IpcBindResult.Bound)
                server.bound(refused)
                server.accepted(accepted)
                server.accepted(rejected)
                server.closed()
                server.disconnected(peer = malloryPeer, openFor = grace)
                server.limitReached(LIMIT)
                server.staleSocketDeleted(path)
                server.closeFailed(CloseStep.SocketPath, cause)
                held.hold()
                held.staleSocketDeleted(path)
                held.closeFailed(CloseStep.StagedSocket, cause)
                held.release()
                engine.started()
                engine.bindFailed(refused)
                engine.acceptFailed()
                engine.stalled()
                engine.forced(grace)
                engine.stopped()
                engine.lost()
                engine.rejected(Rejection.Malformed)
            }
        }
        val allocated = allocatedBy { calls ->
            logger.checks = 0L
            run(calls)
        }

        val bounded = BOUNDED_RECORDS * powersOfTwoInCalls()
        logger.checks shouldBe CALLS * RECORDS_PER_CALL + bounded
        allocated shouldBeLessThan BUDGET_BYTES
        writer.failureCount shouldBe 0L
    }
})
