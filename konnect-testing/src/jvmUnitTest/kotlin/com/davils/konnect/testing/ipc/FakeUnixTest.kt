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

package com.davils.konnect.testing.ipc

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.PathStyle
import com.davils.katalog.files.permissions
import com.davils.konnect.ipc.core.transport.unix.AddressInUseException
import com.davils.konnect.ipc.core.transport.unix.FileKind
import com.davils.konnect.ipc.core.transport.unix.SocketClosedException
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import java.io.IOException

private const val SIZE: Int = 8
private const val CHUNK: Int = 3
private const val BROKEN: String = "broken"
private val root: FilePath = FilePath.parse("/", PathStyle.Posix)
private val temporary: FilePath = root.resolve("tmp")
private val directory: FilePath = temporary.resolve("konnect-alice")
private val socket: FilePath = directory.resolve("s.sock")
private val failure = IOException(BROKEN)

class FakeUnixTest : FunSpec({
    context("the fake environment") {
        test("names its user, its temporary directory and its variables") {
            val environment = FakeIpcEnvironment(variables = mapOf("HOME" to "/home/alice"))

            environment.userName shouldBe FakeIpcEnvironment.USER
            environment.temporaryDirectory shouldBe temporary
            environment.temporaryDirectory.isAbsolute shouldBe true
            environment.variable("HOME") shouldBe "/home/alice"
            environment.variable("PATH").shouldBeNull()
        }

        test("has no variables unless it is given some") {
            val environment = FakeIpcEnvironment()

            environment.variable("HOME").shouldBeNull()
        }
    }

    context("the fake unix socket api") {
        test("remembers paths, owners and permissions") {
            val api = FakeUnixSocketApi(existing = setOf(socket))
            val private = permissions("rw-------")

            api.createDirectories(directory)
            api.restrict(socket, private)
            api.delete(socket)

            api.exists(directory) shouldBe true
            api.exists(socket) shouldBe false
            api.isWritable(socket) shouldBe true
            api.owner(directory) shouldBe FakeIpcEnvironment.USER
            api.permissions[socket] shouldBe private
            api.deleted shouldBe listOf(socket)
            api.bind(socket) shouldBe api.server
            api.exists(socket) shouldBe true
            api.connect(socket).peerUser() shouldBe FakeIpcEnvironment.USER
        }

        test("knows the kind of everything that exists and forgets it with the path") {
            val api = FakeUnixSocketApi(existing = setOf(socket))
            val lockFile = directory.resolve("s.sock.lock")
            api.createDirectories(directory)
            val held = api.lock(lockFile).shouldNotBeNull()
            held.close()

            api.kindOf(socket) shouldBe FileKind.Socket
            api.kindOf(directory) shouldBe FileKind.Directory
            api.kindOf(lockFile) shouldBe FileKind.Other
            api.kindOf(root).shouldBeNull()
            api.place(socket, FileKind.SymbolicLink)
            api.kindOf(socket) shouldBe FileKind.SymbolicLink
            api.delete(socket)
            api.kindOf(socket).shouldBeNull()
            api.bind(socket)
            api.kindOf(socket) shouldBe FileKind.Socket
        }

        test("moves a path to its target") {
            val staged = directory.resolve("staged")
            val api = FakeUnixSocketApi(existing = setOf(staged))

            api.move(source = staged, target = socket)

            api.exists(staged) shouldBe false
            api.exists(socket) shouldBe true
            api.moved shouldBe listOf(staged to socket)
        }

        test("never moves a path onto one that exists") {
            val staged = directory.resolve("staged")
            val api = FakeUnixSocketApi(existing = setOf(staged, socket))

            shouldThrow<AddressInUseException> { api.move(source = staged, target = socket) }

            api.exists(staged) shouldBe true
            api.moved shouldBe emptyList()
        }

        test("hands a lock to one holder at a time and frees it when the holder closes it") {
            val lockFile = directory.resolve("s.sock.lock")
            val api = FakeUnixSocketApi()

            val held = api.lock(lockFile).shouldNotBeNull()

            api.lock(lockFile) shouldBe null
            api.locked shouldBe setOf(lockFile)
            api.exists(lockFile) shouldBe true
            held.close()
            api.locked shouldBe emptySet()
            val again = api.lock(lockFile)
            again.shouldNotBeNull().close()
        }

        test("fails where it was told to") {
            val api = FakeUnixSocketApi(
                directoryFailure = failure,
                bindFailure = failure,
                restrictFailure = failure,
                moveFailure = failure,
            )
            val none = permissions("---------")

            shouldThrow<IOException> { api.createDirectories(directory) }
            shouldThrow<IOException> { api.bind(socket) }
            shouldThrow<IOException> { api.restrict(socket, none) }
            shouldThrow<IOException> { api.move(source = directory, target = socket) }
            api.moved shouldBe emptyList()
            api.restrict(directory, none)
            api.permissions[directory] shouldBe none
            api.restrict(root, none)
            api.permissions[root] shouldBe none
        }
    }

    context("the fake unix server socket") {
        test("hands out its sockets, wakes up and closes") {
            val socket = FakeUnixSocket()
            val server = FakeUnixServerSocket(listOf(socket, null))

            server.accept() shouldBe socket
            server.accept().shouldBeNull()
            server.wakeup()
            server.accept().shouldBeNull()
            shouldThrow<IOException> { server.close() }
            server.wakeups shouldBe 1
            server.closes shouldBe 1
            shouldThrow<IOException> { FakeUnixServerSocket(failure = failure).accept() }
        }

        test("closes quietly when told to") {
            val server = FakeUnixServerSocket(closeFailure = null)

            server.close()

            server.closes shouldBe 1
        }
    }

    context("the fake unix socket") {
        test("reads as it was told and then fails") {
            val socket = FakeUnixSocket(peerName = null, reads = listOf(CHUNK, 0, -1), readFailure = failure)
            val buffer = ByteArray(SIZE)

            socket.read(target = buffer, offset = 0, length = SIZE) shouldBe CHUNK
            socket.read(target = buffer, offset = CHUNK, length = SIZE - CHUNK) shouldBe 0
            socket.read(target = buffer, offset = CHUNK, length = SIZE - CHUNK) shouldBe -1
            shouldThrow<IOException> { socket.read(target = buffer, offset = 0, length = SIZE) }
            shouldThrow<IOException> { socket.peerUser() }
            shouldThrow<SocketClosedException> { FakeUnixSocket().read(target = buffer, offset = 0, length = SIZE) }
        }

        test("writes in chunks and shuts its output down") {
            val socket = FakeUnixSocket(writeChunk = CHUNK)
            val buffer = ByteArray(SIZE)

            socket.write(source = buffer, offset = 0, length = SIZE) shouldBe CHUNK
            socket.written shouldBe CHUNK
            socket.shutdownOutput()
            socket.isOutputShut shouldBe true
            socket.close()
            socket.closes shouldBe 1
        }

        test("fails to write, shut down and close as it was told") {
            val socket = FakeUnixSocket(writeFailure = failure, closeFailure = failure)

            shouldThrow<IOException> { socket.write(source = ByteArray(SIZE), offset = 0, length = SIZE) }
            shouldThrow<IOException> { socket.shutdownOutput() }
            shouldThrow<IOException> { socket.close() }
            socket.closes shouldBe 1
        }
    }
})
