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

import com.davils.konnect.ipc.core.log.bounded
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.record.LogEventBuilder

private const val ADDRESS_IN_USE: String = "address_in_use"
private const val ACCESS_DENIED: String = "access_denied"
private const val UNAVAILABLE: String = "unavailable"
private const val FAILED: String = "failed"
private const val ALREADY_BOUND: String = "already_bound"
private const val CLOSED: String = "closed"
private const val BOUND: String = "bound"

internal fun LogEventBuilder.address(address: String) {
    field(name = ADDRESS_KEY, value = address)
}

internal fun LogEventBuilder.refusal(result: IpcBindResult) {
    field(name = OUTCOME_KEY, value = labelOf(result))
    (result as? IpcBindResult.Unavailable)?.let { unavailable -> unavailable(unavailable) }
    (result as? IpcBindResult.Failed)?.let { failed -> failed(failed) }
}

internal fun labelOf(result: IpcBindResult): String = when (result) {
    IpcBindResult.Bound -> BOUND
    IpcBindResult.AlreadyBound -> ALREADY_BOUND
    IpcBindResult.Closed -> CLOSED
    IpcBindResult.AddressInUse -> ADDRESS_IN_USE
    IpcBindResult.AccessDenied -> ACCESS_DENIED
    is IpcBindResult.Unavailable -> UNAVAILABLE
    is IpcBindResult.Failed -> FAILED
}

private fun LogEventBuilder.unavailable(result: IpcBindResult.Unavailable) {
    field(name = REASON_KEY, value = bounded(result.reason))
}

private fun LogEventBuilder.failed(result: IpcBindResult.Failed) {
    val error = result.error
    field(name = FAILURE_TYPE_KEY, value = bounded(error.description))
    val code = error.code ?: return
    field(name = ERROR_CODE_KEY, value = code)
}
