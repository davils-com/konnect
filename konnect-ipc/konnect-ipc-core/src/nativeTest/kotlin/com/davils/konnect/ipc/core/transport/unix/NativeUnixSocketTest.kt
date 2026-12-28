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

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.permissions
import com.davils.konnect.ipc.core.IpcPlatform
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.uuid.Uuid

private const val MESSAGE: String = "hello over a native socket"
private const val SOCKET: String = "s.sock"
private const val LOCK: String = "s.sock.lock"
private const val MISSING: String = "missing"
private const val LINK: String = "link"
private const val MOVED: String = "moved.sock"
private const val CAPACITY: Int = 256
private const val TOO_LONG: Int = 120

class NativeUnixSocketTest : FunSpec({
    context("a connected pair") {
        test("carries bytes both ways and names the user of the peer") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))
                val client = api.connect(directory.resolve(SOCKET))
                val accepted = server.accept().shouldNotBeNull()
                val bytes = MESSAGE.encodeToByteArray()
                val target = ByteArray(CAPACITY)

                client.write(source = bytes, offset = 0, length = bytes.size) shouldBe bytes.size
                val read = accepted.read(target = target, offset = 0, length = target.size)
                accepted.write(source = bytes, offset = 0, length = bytes.size) shouldBe bytes.size
                val answered = client.read(target = target, offset = read, length = target.size - read)

                read shouldBe bytes.size
                answered shouldBe bytes.size
                target.decodeToString(0, read) shouldBe MESSAGE
                accepted.peerUser() shouldBe IpcPlatform.environment.userName
                client.peerUser() shouldBe IpcPlatform.environment.userName
                listOf(client, accepted).forEach { socket -> socket.close() }
                server.close()
            }
        }

        test("ends the stream once the other side shuts its output down") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))
                val client = api.connect(directory.resolve(SOCKET))
                val accepted = server.accept().shouldNotBeNull()

                client.shutdownOutput()

                accepted.read(target = ByteArray(CAPACITY), offset = 0, length = CAPACITY) shouldBe -1
                listOf(client, accepted).forEach { socket -> socket.close() }
                server.close()
            }
        }

        test("refuses a range outside the array and reads nothing into an empty range") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))
                val client = api.connect(directory.resolve(SOCKET))
                val bytes = ByteArray(CAPACITY)

                shouldThrow<IndexOutOfBoundsException> { client.read(target = bytes, offset = CAPACITY, length = 1) }
                shouldThrow<IndexOutOfBoundsException> { client.write(source = bytes, offset = -1, length = 1) }
                shouldThrow<IndexOutOfBoundsException> { client.write(source = bytes, offset = 0, length = -1) }
                client.read(target = bytes, offset = CAPACITY, length = 0) shouldBe 0
                client.write(source = bytes, offset = CAPACITY, length = 0) shouldBe 0
                client.close()
                server.close()
            }
        }

        test("refuses to read from a closed socket") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))
                val client = api.connect(directory.resolve(SOCKET))
                client.close()

                shouldThrow<SocketClosedException> {
                    client.read(target = ByteArray(CAPACITY), offset = 0, length = CAPACITY)
                }
                server.close()
            }
        }
    }

    context("a server socket") {
        test("returns no socket from an accept that a wakeup ended") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))

                server.wakeup()

                server.accept().shouldBeNull()
                server.close()
            }
        }

        test("refuses a second bind to its path") {
            withSockets { api, directory ->
                val server = api.bind(directory.resolve(SOCKET))

                shouldThrow<AddressInUseException> { api.bind(directory.resolve(SOCKET)) }
                server.close()
            }
        }

        test("leaves a stale path that refuses connections once closed") {
            withSockets { api, directory ->
                api.bind(directory.resolve(SOCKET)).close()

                api.exists(directory.resolve(SOCKET)) shouldBe true
                shouldThrow<ConnectionRefusedException> { api.connect(directory.resolve(SOCKET)) }
            }
        }

        test("refuses a path longer than the address of a socket holds") {
            withSockets { api, directory ->
                shouldThrow<SystemCallException> { api.bind(directory.resolve("n".repeat(TOO_LONG))) }
            }
        }
    }

    context("the file operations") {
        test("move a socket, find its owner and delete it") {
            withSockets { api, directory ->
                api.bind(directory.resolve(SOCKET)).close()

                api.move(source = directory.resolve(SOCKET), target = directory.resolve(MOVED))

                api.exists(directory.resolve(SOCKET)) shouldBe false
                api.owner(directory.resolve(MOVED)) shouldBe IpcPlatform.environment.userName
                api.delete(directory.resolve(MOVED))
                api.exists(directory.resolve(MOVED)) shouldBe false
            }
        }

        test("restrict a directory and find it writable") {
            withSockets { api, directory ->
                api.restrict(directory, permissions("rwx------"))

                api.isWritable(directory) shouldBe true
                api.owner(directory) shouldBe IpcPlatform.environment.userName
            }
        }

        test("tell a socket, a directory, a file and a link apart") {
            withSockets { api, directory ->
                val lockFile = directory.resolve(LOCK)
                val link = directory.resolve(LINK)
                api.bind(directory.resolve(SOCKET)).close()
                val held = api.lock(lockFile).shouldNotBeNull()
                held.close()
                linked(target = directory.toString(), link = link)

                api.kindOf(directory) shouldBe FileKind.Directory
                api.kindOf(directory.resolve(SOCKET)) shouldBe FileKind.Socket
                api.kindOf(lockFile) shouldBe FileKind.Other
                api.kindOf(link) shouldBe FileKind.SymbolicLink
                api.kindOf(directory.resolve(MISSING)).shouldBeNull()
                listOf(lockFile, link).forEach { path -> api.delete(path) }
            }
        }

        test("never restrict what a link leads to and name the owner of the link itself") {
            withSockets { api, directory ->
                val target = directory.resolve("target")
                val link = directory.resolve(LINK)
                api.createDirectories(target)
                linked(target = target.toString(), link = link)

                shouldThrow<SystemCallException> { api.restrict(link, permissions("---------")) }

                api.isWritable(target) shouldBe true
                api.delete(link)
                linked(target = "/", link = link)
                api.owner(link) shouldBe IpcPlatform.environment.userName
                listOf(link, target).forEach { path -> api.delete(path) }
            }
        }

        test("ignore the deletion of a missing path") {
            withSockets { api, directory ->
                api.delete(directory.resolve(MISSING))

                api.exists(directory.resolve(MISSING)) shouldBe false
            }
        }
    }
})

private fun withSockets(test: (UnixSocketApi, FilePath) -> Unit) {
    val api = IpcPlatform.unixSockets ?: return
    val directory = IpcPlatform.environment.temporaryDirectory.resolve("konnect-${Uuid.random().toHexString()}")
    api.createDirectories(directory)
    try {
        test(api, directory)
    } finally {
        api.delete(directory.resolve(SOCKET))
        api.delete(directory)
    }
}
