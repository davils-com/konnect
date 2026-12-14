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

import com.davils.kollect.core.meterRegistry
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.fixture.sumOf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val FAILURES: String = "konnect.ipc.http_server.failures"

class EngineTelemetryTest : FunSpec({
    context("the telemetry of an engine") {
        test("counts a failed accept by its reason") {
            val registry = meterRegistry {}
            val telemetry = EngineTelemetry(registry = registry, address = SERVICE)

            telemetry.acceptFailed()

            registry.sumOf(FAILURES, "address" to SERVICE.toString(), "reason" to "accept") shouldBe 1.0
        }

        test("counts nothing without a registry") {
            val telemetry = EngineTelemetry(registry = null, address = SERVICE)

            telemetry.acceptFailed()
        }
    }
})
