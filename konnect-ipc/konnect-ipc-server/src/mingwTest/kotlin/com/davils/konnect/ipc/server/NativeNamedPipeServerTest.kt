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

@file:OptIn(DavilsInternal::class, ExperimentalUuidApi::class)

package com.davils.konnect.ipc.server

import com.davils.konnect.ipc.client.IpcConnectResult
import com.davils.konnect.ipc.client.ipcClient
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.address.IpcName
import com.davils.konnect.ipc.core.connection.IpcReadResult
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.io.bytestring.ByteString
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val SUFFIX: Int = 12
private val question: ByteString = ByteString(1, 2, 3)
private val answer: ByteString = ByteString(4, 5)

private fun pipeAddress(): IpcAddress.Named {
    val suffix = Uuid.random().toHexString()
    return IpcAddress.Named(IpcName("konnect-test-${suffix.take(SUFFIX)}"))
}

private fun serverAt(address: IpcAddress): IpcServer = ipcServer(Dispatchers.IO) { this.address = address }

class NativeNamedPipeServerTest : FunSpec({
    context("a server and a client on a windows named pipe") {
        test("exchange bytes after each checked the user of the other") {
            val address = pipeAddress()
            val server = serverAt(address)
            server.bind() shouldBe IpcBindResult.Bound
            val client = ipcClient(Dispatchers.IO) { this.address = address }

            coroutineScope {
                val accepting = async { server.accept() }
                val connected = client.connect().shouldBeInstanceOf<IpcConnectResult.Connected>().connection
                val accepted = accepting.await().shouldBeInstanceOf<IpcAcceptResult.Accepted>().connection

                connected.write(question)
                accepted.readExactly(question.size) shouldBe IpcReadResult.Received(question)
                accepted.write(answer)
                connected.readExactly(answer.size) shouldBe IpcReadResult.Received(answer)
                accepted.peer.user shouldBe connected.peer.user
                connected.close()
                accepted.close()
            }
            server.close()
        }

        test("refuses a second server on the same name") {
            val address = pipeAddress()
            val first = serverAt(address)

            first.bind() shouldBe IpcBindResult.Bound
            serverAt(address).bind() shouldBe IpcBindResult.AddressInUse
            first.close()
        }

        test("finds no pipe where nobody listens") {
            ipcClient(Dispatchers.IO) { this.address = pipeAddress() }.connect() shouldBe IpcConnectResult.NotFound
        }
    }
})
