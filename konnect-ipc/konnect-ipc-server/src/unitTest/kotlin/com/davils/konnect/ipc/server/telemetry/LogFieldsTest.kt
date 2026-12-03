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

import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LogFieldsTest : FunSpec({
    context("the label of a bind result") {
        test("names every result in snake case") {
            val labels = listOf(
                IpcBindResult.Bound,
                IpcBindResult.AlreadyBound,
                IpcBindResult.Closed,
                IpcBindResult.AddressInUse,
                IpcBindResult.AccessDenied,
                IpcBindResult.Unavailable("no room"),
                IpcBindResult.Failed(IpcSystemError(code = null, description = "IOException")),
            ).map(::labelOf)

            labels shouldBe listOf(
                "bound",
                "already_bound",
                "closed",
                "address_in_use",
                "access_denied",
                "unavailable",
                "failed",
            )
        }
    }
})
