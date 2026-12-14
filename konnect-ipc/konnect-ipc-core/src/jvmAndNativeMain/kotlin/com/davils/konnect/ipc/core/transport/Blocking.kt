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

package com.davils.konnect.ipc.core.transport

import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the blocking [call] on [dispatcher] and suspends until it finishes, telling the call to stop through
 * [onCancel] as soon as the caller is cancelled while the call runs.
 *
 * It behaves as `blocking` of Kore, which only the JVM offers so far; Konnect moves to that one once Kore offers it on
 * Kotlin/Native as well. The call runs at most once. As long as the caller is not cancelled, `blocking` returns the
 * result of the call or throws its exception, and neither [onCancel] nor [onDiscard] is invoked. A
 * [CancellationException] that does not come from the cancellation of the caller is never thrown as it is, but as the
 * cause of an [IllegalStateException], so the caller does not take it for its own cancellation.
 *
 * When the caller is cancelled before the call started, the call never starts. While the call runs, [onCancel] is
 * invoked exactly once, on the thread that cancels the caller, and the caller waits until the call returns; a result
 * that arrives after that goes to [onDiscard]. A call that threw an exception that is no [CancellationException]
 * passes it on in place of the cancellation. Failures of [onCancel], of [onDiscard] and of a call that broke off after
 * it was told to stop are attached to a new [CancellationException] as suppressed exceptions, and an [Error] among
 * them is thrown in place of the cancellation.
 *
 * @param T the type of the result.
 * @param dispatcher where the call runs, one meant for blocking work.
 * @param onCancel tells the running call to stop; it must be quick, must not block and must be thread-safe.
 * @param onDiscard releases a result that the caller will never receive; does nothing by default.
 * @param call the blocking work.
 * @return the result of [call].
 * @throws CancellationException if the caller is cancelled before it receives the result.
 * @throws IllegalStateException if the call throws a [CancellationException] or [dispatcher] refuses the call while
 *   the caller is not cancelled.
 * @since 2.0.0
 */
@DavilsInternal
public suspend fun <T> blocking(
    dispatcher: CoroutineDispatcher,
    onCancel: () -> Unit,
    onDiscard: (T) -> Unit = {},
    call: () -> T,
): T = BlockingCall(onCancel, onDiscard, call).awaitOn(dispatcher)
