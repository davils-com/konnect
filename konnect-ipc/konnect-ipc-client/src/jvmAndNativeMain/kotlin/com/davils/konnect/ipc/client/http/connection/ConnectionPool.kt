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

package com.davils.konnect.ipc.client.http.connection

import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.concurrency.guard
import kotlinx.coroutines.sync.Semaphore
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.TimeSource

internal class ConnectionPool(
    private val maxIdle: Int,
    maxConnections: Int,
    private val idleTimeout: Duration,
    private val timeSource: TimeSource,
) {
    private val idle: ArrayDeque<IdleConnection> = ArrayDeque()

    private val lock = guard()

    private val permits: Semaphore = Semaphore(maxConnections)

    private val closed = AtomicBoolean(false)

    val idleCount: Int get() = lock.locked { idle.size }

    val freePermits: Int get() = permits.availablePermits

    suspend fun lease(open: suspend () -> HttpConnection): HttpConnection {
        permits.acquire()
        var leased: HttpConnection? = null
        try {
            val connection = take() ?: open()
            connection.lease()
            leased = connection
            return connection
        } finally {
            releaseUnless(leased)
        }
    }

    fun release(connection: HttpConnection, isReusable: Boolean) {
        if (!connection.endLease()) return
        kept(connection, isReusable)
        permits.release()
    }

    fun closeAll(): Int {
        closed.store(true)
        return drained()
    }

    private fun releaseUnless(leased: HttpConnection?) {
        if (leased != null) return
        permits.release()
    }

    private fun drained(): Int {
        if (!closed.load()) return 0
        var count = 0
        var candidate = polled()
        while (candidate != null) {
            candidate.connection.close()
            count += 1
            candidate = polled()
        }
        return count
    }

    private fun kept(connection: HttpConnection, isReusable: Boolean) {
        val isKept = isReusable && connection.isOpen && connection.isQuiet && stored(connection)
        if (!isKept) {
            connection.close()
            return
        }
        val _ = drained()
    }

    private fun stored(connection: HttpConnection): Boolean = lock.locked {
        val hasRoom = idle.size < maxIdle && !closed.load()
        if (hasRoom) idle.addLast(IdleConnection(connection, timeSource.markNow()))
        hasRoom
    }

    private fun polled(): IdleConnection? = lock.locked { idle.removeFirstOrNull() }

    private fun take(): HttpConnection? {
        var candidate = polled()
        while (candidate != null && !candidate.isUsable(idleTimeout)) {
            candidate.connection.close()
            candidate = polled()
        }
        return candidate?.connection
    }
}
