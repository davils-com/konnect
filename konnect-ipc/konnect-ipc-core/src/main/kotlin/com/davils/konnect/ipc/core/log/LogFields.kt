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

package com.davils.konnect.ipc.core.log

import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.record.LogEventBuilder

private const val CUT: String = "[cut]"
private const val ANONYMOUS: String = "<anonymous>"
private const val FAILURE_TYPE_KEY: String = "error.type"
private const val PEER_USER_KEY: String = "konnect.ipc.peer.user"
private const val PEER_PROCESS_KEY: String = "konnect.ipc.peer.process_id"

/**
 * Cuts [text] to [Limits.MAX_LOGGED_TEXT_LENGTH] characters, ending in `[cut]`, without splitting a surrogate pair.
 *
 * @param text the text of a caller, a peer or the operating system.
 * @return [text] if it is short enough, its cut form otherwise.
 * @since 2.0.0
 */
@DavilsInternal
public fun bounded(text: String): String {
    if (text.length <= Limits.MAX_LOGGED_TEXT_LENGTH) return text
    val kept = Limits.MAX_LOGGED_TEXT_LENGTH - CUT.length
    val end = (kept - 1).takeIf { last -> text[last].isHighSurrogate() } ?: kept
    return text.take(end) + CUT
}

/**
 * Adds the type of [cause] as `error.type` and, with [FailureLogging.Full], the failure itself.
 *
 * @receiver the record.
 * @param cause the failure.
 * @param settings the logging that says how much of a failure is shown.
 * @since 2.0.0
 */
@DavilsInternal
public fun LogEventBuilder.failure(cause: Throwable, settings: IpcLogging) {
    field(name = FAILURE_TYPE_KEY, value = cause::class.simpleName ?: ANONYMOUS)
    if (settings.failures == FailureLogging.Full) cause(cause)
}

/**
 * Adds the user of [peer] as `konnect.ipc.peer.user`, cut by [bounded], and its process as
 * `konnect.ipc.peer.process_id`; what could not be read is null.
 *
 * @receiver the record.
 * @param peer the peer.
 * @since 2.0.0
 */
@DavilsInternal
public fun LogEventBuilder.peer(peer: IpcPeer) {
    val user = peer.user?.toString()
    field(name = PEER_USER_KEY, value = user?.let(::bounded))
    val process = peer.processId
    if (process == null) return field(name = PEER_PROCESS_KEY, value = null)
    field(name = PEER_PROCESS_KEY, value = process)
}
