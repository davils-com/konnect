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

package com.davils.konnect.ipc.client.http.fixture

import com.davils.konnect.ipc.client.IpcConnectResult
import com.davils.konnect.ipc.client.IpcConnector
import com.davils.konnect.ipc.client.http.IpcHttp
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.connection.IpcWriteResult
import com.davils.konnect.ipc.core.transport.IpcChannel
import com.davils.konnect.ipc.core.transport.IpcChannelRead
import com.davils.konnect.testing.ipc.TestIpc
import com.davils.kore.core.annotation.DavilsInternal
import io.ktor.client.HttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.yield

private const val BUFFER: Int = 1024

private val broken = IpcSystemError(code = 1, description = "broken")

internal class BreakingAfterAnswer(
    answer: String,
    private val single: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : IpcChannel {
    private val request = StringBuilder()
    private val written = CompletableDeferred<Unit>()
    private val pending = ArrayDeque(listOf(answer.encodeToByteArray()))

    val sent: String get() = request.toString()

    override val peer: IpcPeer = TestIpc.SERVER

    fun client(): HttpClient = HttpClient(IpcHttp) {
        engine {
            dispatcher = single
            connector = IpcConnector { IpcConnectResult.Connected(IpcConnection(this@BreakingAfterAnswer, BUFFER)) }
        }
    }

    override suspend fun read(target: ByteArray, offset: Int, length: Int): IpcChannelRead {
        written.await()
        val bytes = pending.removeFirstOrNull() ?: return broke()
        bytes.copyInto(destination = target, destinationOffset = offset)
        return IpcChannelRead.Read(bytes.size)
    }

    override suspend fun write(source: ByteArray, offset: Int, length: Int): IpcWriteResult {
        request.append(source.decodeToString(startIndex = offset, endIndex = offset + length))
        written.complete(Unit)
        return IpcWriteResult.Written
    }

    override suspend fun closeOutput(): IpcWriteResult = IpcWriteResult.Written

    override fun close() {
        written.complete(Unit)
    }

    private suspend fun broke(): IpcChannelRead {
        yield()
        return IpcChannelRead.Failed(broken)
    }
}
