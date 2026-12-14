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

package com.davils.konnect.ipc.server.telemetry

import com.davils.kollect.core.meterRegistry
import com.davils.konnect.ipc.server.fixture.SERVICE
import com.davils.konnect.ipc.server.fixture.sumOf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val EVENTS_REJECTED: String = "konnect.ipc.events.rejected"

class ServerMetersTest : FunSpec({
    context("the meters of a server") {
        test("count every event the bus rejected") {
            val registry = meterRegistry {}
            val meters = ServerMeters(registry = registry, address = SERVICE)

            meters.eventRejected()
            meters.eventRejected()

            registry.sumOf(EVENTS_REJECTED, "address" to SERVICE.toString()) shouldBe 2.0
        }

        test("count nothing without a registry") {
            val meters = ServerMeters(registry = null, address = SERVICE)

            meters.eventRejected()
            meters.rejected()
            meters.opened()
            meters.closed()
        }
    }
})
