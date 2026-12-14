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

package com.davils.konnect.ipc.core.transport.unix

import com.davils.kore.core.annotation.DavilsInternal
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign

private const val CLOSED: String = "the socket is closed"

@OptIn(ExperimentalAtomicApi::class)
internal class SocketDescriptor(
    private val value: Int,
    private val abort: (Int) -> Unit,
    private val release: (Int) -> Unit,
) {
    private val users = AtomicInt(0)
    private val closing = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    val isClosing: Boolean get() = closing.load()

    fun <T> use(call: (Int) -> T): T {
        if (!entered()) throw SocketClosedException(CLOSED)
        try {
            return call(value)
        } finally {
            left()
        }
    }

    fun close() {
        if (!closing.compareAndSet(expectedValue = false, newValue = true)) return
        abort(value)
        if (users.load() == 0) released()
    }

    private fun entered(): Boolean {
        users += 1
        if (!closing.load()) return true
        left()
        return false
    }

    private fun left() {
        val remaining = users.addAndFetch(-1)
        if (remaining == 0 && closing.load()) released()
    }

    private fun released() {
        if (!released.compareAndSet(expectedValue = false, newValue = true)) return
        release(value)
    }
}
