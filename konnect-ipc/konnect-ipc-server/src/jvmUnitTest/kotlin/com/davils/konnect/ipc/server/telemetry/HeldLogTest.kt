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
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.konnect.ipc.server.fixture.DisabledLogger
import com.davils.konnect.ipc.server.fixture.HELPER
import com.davils.konnect.ipc.server.fixture.RecordingLogger
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.IOException

private const val STALE: String = "An IPC server deleted a socket left behind by a server that is gone"
private const val CLOSE_FAILED: String = "An IPC server could not release a part of its socket"
private val path: FilePath = FilePath.parse("/run/helper.sock", PathStyle.Posix)

private fun heldBy(logger: RecordingLogger): HeldLog {
    val telemetry = ipcTelemetry { logging { this.logger = logger } }
    return HeldLog(ServerLog(LogWriter(telemetry.logging), HELPER))
}

class HeldLogTest : FunSpec({
    context("a record") {
        test("is written at once while nobody holds the log") {
            val logger = RecordingLogger()

            heldBy(logger).staleSocketDeleted(path)

            logger.messages shouldBe listOf(STALE)
        }

        test("is held until the last holder releases the log, then written in order") {
            val logger = RecordingLogger()
            val held = heldBy(logger)
            held.hold()
            held.hold()

            held.staleSocketDeleted(path)
            held.closeFailed(CloseStep.ServerSocket, IOException("closed"))
            held.release()
            val whileHeld = logger.messages
            held.release()

            whileHeld shouldBe emptyList()
            logger.messages shouldBe listOf(STALE, CLOSE_FAILED)
        }

        test("of a level the logger does not write is never held") {
            val logger = DisabledLogger()
            val held = HeldLog(ServerLog(LogWriter(ipcTelemetry { logging { this.logger = logger } }.logging), HELPER))
            held.hold()

            held.staleSocketDeleted(path)
            held.closeFailed(CloseStep.ServerSocket, IOException("closed"))
            held.release()

            logger.checks shouldBe 2L
        }
    }
})
