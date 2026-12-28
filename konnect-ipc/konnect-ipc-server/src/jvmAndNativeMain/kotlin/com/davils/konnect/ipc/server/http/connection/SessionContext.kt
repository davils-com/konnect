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

package com.davils.konnect.ipc.server.http.connection

import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.server.http.engine.EngineLog
import com.davils.konnect.ipc.server.http.engine.EngineTelemetry
import io.ktor.server.application.Application
import io.ktor.server.engine.EnginePipeline
import kotlin.time.Duration

internal data class SessionContext(
    val idleTimeout: Duration,
    val requestBodyTimeout: Duration,
    val responseWriteTimeout: Duration,
    val maxHeaderSize: Int,
    val maxRequestBodySize: Long,
    val maxRequestsPerConnection: Int,
    val telemetry: EngineTelemetry,
    val log: EngineLog,
    val address: IpcAddress,
    val pipeline: EnginePipeline,
    val application: () -> Application,
)
