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

package com.davils.konnect.ipc.server

import com.davils.katalog.files.FilePath
import com.davils.konnect.ipc.client.IpcConnectResult
import com.davils.konnect.ipc.client.ipcClient
import com.davils.konnect.ipc.core.IpcPlatform
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.address.IpcName
import com.davils.konnect.ipc.core.connection.IpcReadResult
import com.davils.konnect.ipc.core.transport.unix.FileKind
import com.davils.konnect.ipc.core.transport.unix.UnixSocket
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.io.bytestring.ByteString
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

private const val CANCELLATION: Int = 2_000
private const val RACES: Int = 50
private const val NAME_DIGITS: Int = 12
private const val MAX_WAITING: Int = 4_096
private val question: ByteString = ByteString(1, 2, 3)
private val answer: ByteString = ByteString(4, 5)

private fun socketAddress(): IpcAddress.UnixSocket {
    val directory = IpcPlatform.environment.temporaryDirectory
    return IpcAddress.UnixSocket(directory.resolve("konnect-${Uuid.random().toHexString()}.sock"))
}

private fun serverAt(address: IpcAddress): IpcServer = ipcServer(Dispatchers.IO) { this.address = address }

private fun uniqueName(): IpcAddress.Named {
    val digits = Uuid.random().toHexString()
    return IpcAddress.Named(IpcName("konnect-${digits.take(NAME_DIGITS)}"))
}

private suspend fun exchanged(server: IpcServer, address: IpcAddress) {
    val client = ipcClient(Dispatchers.IO) { this.address = address }
    coroutineScope {
        val accepting = async { server.accept() }
        val connected = client.connect().shouldBeInstanceOf<IpcConnectResult.Connected>().connection
        val accepted = accepting.await().shouldBeInstanceOf<IpcAcceptResult.Accepted>().connection
        connected.write(question)
        accepted.readExactly(question.size) shouldBe IpcReadResult.Received(question)
        connected.close()
        accepted.close()
    }
}

private suspend fun boundAtOnce(servers: List<IpcServer>): List<IpcBindResult> = coroutineScope {
    val start = CompletableDeferred<Unit>()
    val binding = servers.map { server ->
        async(Dispatchers.IO) {
            start.await()
            server.bind()
        }
    }
    start.complete(Unit)
    binding.awaitAll()
}

private fun filledBacklog(path: FilePath): List<UnixSocket> {
    val sockets = IpcPlatform.unixSockets.shouldNotBeNull()
    val connects = generateSequence { connectedOrNull(sockets, path) }
    val waiting = connects.take(MAX_WAITING).toList()
    waiting.size shouldBeLessThan MAX_WAITING
    return waiting
}

private fun connectedOrNull(sockets: UnixSocketApi, path: FilePath): UnixSocket? = try {
    sockets.connect(path)
} catch (_: IOException) {
    null
}

class NativeUnixServerTest : FunSpec({
    context("a server and a client on a unix domain socket").config(enabledIf = { IpcPlatform.unixSockets != null }) {
        test("exchange bytes after each checked the user of the other") {
            val address = socketAddress()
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
                accepted.peer.user shouldBe IpcUser.UnixUser(IpcPlatform.environment.userName)
                connected.peer.user shouldBe IpcUser.UnixUser(IpcPlatform.environment.userName)
                connected.close()
                accepted.close()
            }
            server.close()
        }

        test("refuses a second server on the same path and takes over the path once the first is closed") {
            val address = socketAddress()
            val first = serverAt(address)

            first.bind() shouldBe IpcBindResult.Bound
            serverAt(address).bind() shouldBe IpcBindResult.AddressInUse
            first.close()
            val second = serverAt(address)
            second.bind() shouldBe IpcBindResult.Bound
            second.close()
        }

        test("keeps serving under its name when a second server of the same process asks for that name") {
            val address = uniqueName()
            val first = serverAt(address)
            first.bind() shouldBe IpcBindResult.Bound

            coroutineScope {
                val probe = async { first.accept() }
                serverAt(address).bind() shouldBe IpcBindResult.AddressInUse
                val probed = probe.await().shouldBeInstanceOf<IpcAcceptResult.Accepted>()
                probed.connection.close()
            }

            exchanged(first, address)
            first.close()
        }

        test("lets only one of two servers that bind at the same moment take the path") {
            repeat(RACES) {
                val address = socketAddress()
                val servers = List(2) { serverAt(address) }

                val results = boundAtOnce(servers)

                results.count { result -> result == IpcBindResult.Bound } shouldBe 1
                results.count { result -> result == IpcBindResult.AddressInUse } shouldBe 1
                servers.forEach(IpcServer::close)
            }
        }

        test("keeps a server whose backlog is full when a second server asks for its path") {
            val address = socketAddress()
            val first = serverAt(address)
            first.bind() shouldBe IpcBindResult.Bound
            val waiting = filledBacklog(address.path)

            serverAt(address).bind() shouldBe IpcBindResult.AddressInUse

            waiting.forEach(UnixSocket::close)
            IpcPlatform.unixSockets.shouldNotBeNull().exists(address.path) shouldBe true
            first.close()
        }

        test("never deletes something at its path that is no socket") {
            val address = socketAddress()
            val sockets = IpcPlatform.unixSockets.shouldNotBeNull()
            sockets.createDirectories(address.path)

            val refused = serverAt(address).bind()

            refused.shouldBeInstanceOf<IpcBindResult.Unavailable>()
            sockets.kindOf(address.path) shouldBe FileKind.Directory
            sockets.delete(address.path)
        }

        test("hands a client to the accept that still waits when another one was cancelled") {
            val address = socketAddress()
            val server = serverAt(address)
            server.bind() shouldBe IpcBindResult.Bound

            coroutineScope {
                val accepts = List(2) { async(Dispatchers.IO) { server.accept() } }
                withTimeout(CANCELLATION.milliseconds) { accepts.first().cancelAndJoin() }

                val client = ipcClient(Dispatchers.IO) { this.address = address }
                val connected = client.connect().shouldBeInstanceOf<IpcConnectResult.Connected>().connection

                val waiting = accepts.last()
                val accepted = waiting.await().shouldBeInstanceOf<IpcAcceptResult.Accepted>()
                connected.close()
                accepted.connection.close()
            }
            server.close()
        }

        test("refuses a client when no server listens") {
            val client = ipcClient(Dispatchers.IO) { this.address = socketAddress() }

            client.connect() shouldBe IpcConnectResult.NotFound
        }
    }
})
