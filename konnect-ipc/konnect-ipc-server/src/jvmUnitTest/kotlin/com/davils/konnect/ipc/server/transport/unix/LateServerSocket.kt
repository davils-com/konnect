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

package com.davils.konnect.ipc.server.transport.unix

import com.davils.konnect.ipc.core.transport.unix.SocketClosedException
import com.davils.konnect.ipc.core.transport.unix.UnixServerSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocket
import com.davils.kore.core.annotation.DavilsInternal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val PATIENCE_SECONDS: Long = 5L

internal class LateServerSocket(private val client: UnixSocket) : UnixServerSocket {
    val entered = CountDownLatch(1)

    val wakeups = AtomicInteger(0)

    private val woken = CountDownLatch(1)

    private val accepts = AtomicInteger(0)

    override fun accept(): UnixSocket {
        val isFirst = accepts.getAndIncrement() == 0
        if (!isFirst) throw SocketClosedException("only one client")
        entered.countDown()
        check(woken.await(PATIENCE_SECONDS, TimeUnit.SECONDS)) { "Nothing woke the server" }
        return client
    }

    override fun wakeup() {
        wakeups.incrementAndGet()
        woken.countDown()
    }

    override fun close() {
        woken.countDown()
    }
}
