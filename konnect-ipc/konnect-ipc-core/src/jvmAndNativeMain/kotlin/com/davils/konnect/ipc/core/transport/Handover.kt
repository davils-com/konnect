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
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Hands a resource that was opened on another dispatcher to its caller, or releases it.
 *
 * A coroutine that is cancelled or runs into a timeout after a blocking call returned, but before its result was
 * delivered, throws the result away, so a socket the call opened would stay open until the process ends. The call
 * [offer]s the resource as soon as it is open; when [deliver] ends without it, the resource goes to [onDiscard],
 * exactly once and before [deliver] returns or throws. One instance serves one call.
 *
 * @param T the type of the resource.
 * @param onDiscard releases a resource its caller never receives; it must be quick and must not throw.
 * @since 2.2.0
 */
@DavilsInternal
@OptIn(ExperimentalAtomicApi::class)
public class Handover<T : Any>(private val onDiscard: (T) -> Unit) {
    private val offered = AtomicReference<T?>(null)

    /**
     * Notes [value] as the resource to hand over; called by the blocking work, on any thread.
     *
     * @param value the open resource.
     * @return [value].
     * @since 2.2.0
     */
    public fun offer(value: T): T {
        offered.store(value)
        return value
    }

    /**
     * Runs [open] and returns what it returned; a resource that was offered is released when [open] throws or returns
     * `null`. [open] must not end before the blocking work did.
     *
     * @param R the type of the result, the resource or `null`.
     * @param open waits for the blocking work.
     * @return the result of [open].
     * @since 2.2.0
     */
    public suspend fun <R : T?> deliver(open: suspend () -> R): R {
        var isDelivered = false
        try {
            val result = open()
            isDelivered = result != null
            return result
        } finally {
            if (!isDelivered) offered.exchange(null)?.let(onDiscard)
        }
    }
}
