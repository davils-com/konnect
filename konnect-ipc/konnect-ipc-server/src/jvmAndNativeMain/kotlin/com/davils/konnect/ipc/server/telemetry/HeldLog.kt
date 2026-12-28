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

@file:OptIn(ExperimentalAtomicApi::class, DavilsInternal::class)

package com.davils.konnect.ipc.server.telemetry

import com.davils.katalog.files.FilePath
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.konnect.ipc.server.transport.ListenLog
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.concurrency.guard
import kotlinx.io.IOException
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.minusAssign
import kotlin.concurrent.atomics.plusAssign

internal class HeldLog(private val log: ServerLog) : ListenLog {
    private val held: ArrayDeque<() -> Unit> = ArrayDeque()

    private val lock = guard()

    private val holders: AtomicInt = AtomicInt(0)

    private val takeFirst: () -> (() -> Unit)? = { held.removeFirstOrNull() }

    override fun staleSocketDeleted(path: FilePath) {
        if (!log.isStaleSocketWritten) return
        hold { log.staleSocketDeleted(path) }
    }

    override fun closeFailed(step: CloseStep, cause: IOException) {
        if (!log.isCloseFailureWritten) return
        hold { log.closeFailed(step, cause) }
    }

    fun hold() {
        holders += 1
    }

    fun release() {
        holders -= 1
        drained()
    }

    private fun hold(record: () -> Unit) {
        lock.locked { held.addLast(record) }
        drained()
    }

    private fun drained() {
        if (holders.load() > 0) return
        var next = polled()
        while (next != null) {
            next()
            next = polled()
        }
    }

    private fun polled(): (() -> Unit)? = lock.locked(takeFirst)
}
