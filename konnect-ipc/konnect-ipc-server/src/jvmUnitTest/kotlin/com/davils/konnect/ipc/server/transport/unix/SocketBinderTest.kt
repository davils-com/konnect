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

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.permissions
import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.access.IpcAccess
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.access.ipcAccess
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.connection.IpcSystemError
import com.davils.konnect.ipc.core.transport.unix.AddressInUseException
import com.davils.konnect.ipc.core.transport.unix.ConnectionRefusedException
import com.davils.konnect.ipc.core.transport.unix.FileKind
import com.davils.konnect.ipc.core.transport.unix.SocketLocation
import com.davils.konnect.ipc.core.transport.unix.UnixSocketApi
import com.davils.konnect.ipc.server.fixture.HELPER_DIRECTORY
import com.davils.konnect.ipc.server.fixture.HELPER_SOCKET
import com.davils.konnect.ipc.server.fixture.ROOT
import com.davils.konnect.ipc.server.fixture.RecordingListenLog
import com.davils.konnect.ipc.server.fixture.immediate
import com.davils.konnect.ipc.server.fixture.refusal
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.transport.CloseStep
import com.davils.konnect.ipc.server.transport.ListenOutcome
import com.davils.konnect.testing.ipc.FakeUnixSocket
import com.davils.konnect.testing.ipc.FakeUnixSocketApi
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.IOException

private const val TOKEN: String = "0badc0de"
private const val MALLORY: String = "mallory"
private const val SHORT_SOCKET: String = "h.sock"
private val directory: FilePath = HELPER_DIRECTORY
private val socketPath: FilePath = HELPER_SOCKET
private val stagingDirectory: FilePath = directory.resolve(".konnect-$TOKEN")
private val stagingSocket: FilePath = stagingDirectory.resolve("s")
private val lockFile: FilePath = directory.resolve("helper.sock.lock")
private val managed = SocketLocation(socketPath, managedDirectory = directory)
private val explicit = SocketLocation(socketPath, managedDirectory = null)
private val shared: IpcAccess = ipcAccess { allow(IpcUser.UnixUser.ROOT) }
private val private = permissions("rwx------")
private val unexplained: IpcBindResult = IpcBindResult.Failed(IpcSystemError(code = null, description = "IOException"))

private fun bind(
    api: UnixSocketApi,
    location: SocketLocation = managed,
    access: IpcAccess = IpcAccess.CURRENT_USER,
    log: RecordingListenLog = RecordingListenLog(),
): ListenOutcome = SocketBinder(
    api = api,
    userName = "alice",
    dispatcher = immediate(),
    log = log,
    tokens = { TOKEN },
).bind(location, access)

class SocketBinderTest : FunSpec({
    context("binding for the current user only") {
        test("keeps the directory, the staging directory and the socket private") {
            val api = FakeUnixSocketApi()

            bind(api).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.permissions[directory] shouldBe private
            api.permissions[stagingDirectory] shouldBe private
            api.permissions[stagingSocket] shouldBe permissions("rw-------")
        }
    }

    context("binding for other users") {
        test("opens the socket and leaves the check to the server") {
            val api = FakeUnixSocketApi()

            bind(api, access = shared).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.permissions[directory] shouldBe permissions("rwx--x--x")
            api.permissions[stagingDirectory] shouldBe private
            api.permissions[stagingSocket] shouldBe permissions("rw-rw-rw-")
        }
    }

    context("staging") {
        test("binds and restricts the socket in its private directory before it moves it to its path") {
            val api = RecordingUnixSocketApi()

            bind(api).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.operations shouldBe listOf(
                "restrict $directory",
                "lock $lockFile",
                "restrict $stagingDirectory",
                "bind $stagingSocket",
                "restrict $stagingSocket",
                "move $stagingSocket $socketPath",
            )
        }

        test("leaves the socket at its path and removes the staging directory") {
            val api = FakeUnixSocketApi()

            bind(api)

            api.moved shouldBe listOf(stagingSocket to socketPath)
            api.exists(socketPath) shouldBe true
            api.exists(stagingDirectory) shouldBe false
            api.exists(stagingSocket) shouldBe false
        }

        test("is named by a secure random token of eight hexadecimal digits") {
            val api = FakeUnixSocketApi()

            val binder = SocketBinder(
                api = api,
                userName = "alice",
                dispatcher = immediate(),
                log = RecordingListenLog(),
            )

            binder.bind(managed, IpcAccess.CURRENT_USER)

            val staged = api.moved.single().first
            val stagingName = staged.parent?.name
            stagingName.shouldNotBeNull() shouldMatch Regex("\\.konnect-[0-9a-f]{8}")
        }

        test("that exists already is never taken over or removed") {
            val api = FakeUnixSocketApi(existing = setOf(stagingDirectory))

            bind(api).refusal() shouldBe IpcBindResult.AccessDenied

            api.deleted shouldNotContain stagingDirectory
        }

        test("that belongs to somebody else once it was created is refused and left alone") {
            val api = RecordingUnixSocketApi(owners = mapOf(stagingDirectory to MALLORY))

            bind(api, location = explicit).refusal() shouldBe IpcBindResult.AccessDenied

            api.fake.deleted shouldNotContain stagingDirectory
        }

        test("that would not fit the address of a socket is refused") {
            val longest = Limits.MAX_SOCKET_PATH_BYTES - ROOT.toString().length - SHORT_SOCKET.length - 1
            val fitting = ROOT.resolve("d".repeat(longest)).resolve(SHORT_SOCKET)

            val outcome = bind(FakeUnixSocketApi(), location = SocketLocation(path = fitting, managedDirectory = null))

            IpcAddress.UnixSocket.isValid(fitting) shouldBe true

            outcome.refusal().shouldBeInstanceOf<IpcBindResult.Unavailable>()
        }

        test("closes the server and cleans up when the socket cannot be restricted") {
            val api = RecordingUnixSocketApi(restrictFailures = setOf(stagingSocket))
            val log = RecordingListenLog()

            val outcome = bind(api, log = log)

            outcome shouldBe ListenOutcome.Refused(unexplained)

            log.closeFailures shouldBe listOf(CloseStep.ServerSocket)
            api.fake.server.closes shouldBe 1
            api.fake.deleted shouldBe listOf(stagingSocket, stagingDirectory)
            api.operations shouldNotContain "move $stagingSocket $socketPath"
        }

        test("closes the server and cleans up when the socket cannot be moved") {
            val api = FakeUnixSocketApi(moveFailure = IOException("cross device"))

            val refusal = bind(api).refusal()

            refusal.shouldBeInstanceOf<IpcBindResult.Failed>()

            api.server.closes shouldBe 1
            api.deleted shouldContain stagingDirectory
            api.exists(socketPath) shouldBe false
        }

        test("refuses an address another server took while the socket was staged") {
            val api = RecordingUnixSocketApi(onBind = { fake -> fake.place(socketPath, FileKind.Socket) })

            bind(api).refusal() shouldBe IpcBindResult.AddressInUse

            api.fake.server.closes shouldBe 1
            api.fake.moved shouldBe emptyList()
        }
    }

    context("the lock of the address") {
        test("is held while the server listens") {
            val api = FakeUnixSocketApi()

            bind(api).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.locked shouldBe setOf(lockFile)
        }

        test("that another server holds refuses the bind and keeps a socket that is too busy to answer") {
            val api = FakeUnixSocketApi(
                existing = setOf(socketPath),
                connecting = { throw ConnectionRefusedException("backlog full") },
            )
            val held = api.lock(lockFile).shouldNotBeNull()
            val log = RecordingListenLog()

            bind(api, log = log).refusal() shouldBe IpcBindResult.AddressInUse

            api.deleted shouldNotContain socketPath
            log.staleSockets shouldBe emptyList()
            held.close()
        }

        test("is not asked for when the socket answers") {
            val api = RecordingUnixSocketApi(FakeUnixSocketApi(existing = setOf(socketPath)))

            bind(api).refusal() shouldBe IpcBindResult.AddressInUse

            api.operations shouldNotContain "lock $lockFile"
        }

        test("is released when the bind is refused after it was taken") {
            val api = FakeUnixSocketApi(existing = setOf(stagingDirectory))

            bind(api).refusal() shouldBe IpcBindResult.AccessDenied

            api.locked shouldBe emptySet()
        }

        test("is released when the bind fails after it was taken") {
            val api = FakeUnixSocketApi(moveFailure = IOException("cross device"))

            val refusal = bind(api).refusal()

            refusal.shouldBeInstanceOf<IpcBindResult.Failed>()
            api.locked shouldBe emptySet()
        }

        test("whose file belongs to somebody else is refused and released") {
            val api = RecordingUnixSocketApi(owners = mapOf(lockFile to MALLORY))

            bind(api, location = explicit).refusal() shouldBe IpcBindResult.AccessDenied

            api.fake.locked shouldBe emptySet()
            api.operations shouldNotContain "restrict $stagingDirectory"
        }

        test("that cannot be opened fails the bind without its message") {
            val fake = FakeUnixSocketApi()
            val api = object : UnixSocketApi by fake {
                override fun lock(path: FilePath): AutoCloseable = throw IOException("symbolic link /etc/passwd")
            }

            bind(api).refusal() shouldBe unexplained
        }

        test("that cannot be released after a refusal is reported") {
            val fake = FakeUnixSocketApi(existing = setOf(stagingDirectory))
            val api = object : UnixSocketApi by fake {
                override fun lock(path: FilePath): AutoCloseable = AutoCloseable { throw IOException("busy") }
            }
            val log = RecordingListenLog()

            bind(api, log = log).refusal() shouldBe IpcBindResult.AccessDenied

            log.closeFailures shouldBe listOf(CloseStep.SocketLock)
        }
    }

    context("the directory") {
        test("that cannot be created or belongs to somebody else is refused") {
            bind(FakeUnixSocketApi(directoryFailure = IOException("denied"))).refusal() shouldBe
                IpcBindResult.AccessDenied
            bind(FakeUnixSocketApi(owner = MALLORY)).refusal() shouldBe IpcBindResult.AccessDenied
        }

        test("that is no directory itself, such as a link to one, is refused and never restricted") {
            listOf(FileKind.SymbolicLink, FileKind.Other, FileKind.Socket).forEach { kind ->
                listOf(IpcAccess.CURRENT_USER, shared).forEach { access ->
                    val api = RecordingUnixSocketApi()
                    api.fake.place(directory, kind)

                    bind(api, access = access).refusal() shouldBe IpcBindResult.AccessDenied

                    api.operations shouldBe emptyList()
                }
            }
        }

        test("of an explicit path is left alone") {
            val api = RecordingUnixSocketApi(owners = mapOf(directory to MALLORY))

            bind(api, explicit).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.operations shouldNotContain "restrict $directory"
        }
    }

    context("an existing socket") {
        test("that answers is in use") {
            bind(FakeUnixSocketApi(existing = setOf(socketPath))).refusal() shouldBe IpcBindResult.AddressInUse
        }

        test("that nobody answers is replaced and reported") {
            val api = FakeUnixSocketApi(
                existing = setOf(socketPath),
                connecting = { throw ConnectionRefusedException("refused") },
            )
            val log = RecordingListenLog()

            bind(api, log = log).shouldBeInstanceOf<ListenOutcome.Listening>()

            api.deleted shouldContain socketPath
            log.staleSockets shouldBe listOf(socketPath)
        }

        test("that does not exist is not reported") {
            val log = RecordingListenLog()

            bind(FakeUnixSocketApi(), log = log)

            log.staleSockets shouldBe emptyList()
            log.closeFailures shouldBe emptyList()
        }

        test("that cannot be probed is kept") {
            val api = FakeUnixSocketApi(existing = setOf(socketPath), connecting = { throw IOException("denied") })

            bind(api).refusal() shouldBe IpcBindResult.AddressInUse
        }

        test("that answers has its probe closed") {
            val probe = FakeUnixSocket()

            bind(FakeUnixSocketApi(existing = setOf(socketPath), connecting = { probe }))

            probe.closes shouldBe 1
        }
    }

    context("something at the path that is no socket") {
        test("is never deleted and refuses the bind with the reason") {
            listOf(FileKind.Other, FileKind.Directory, FileKind.SymbolicLink).forEach { kind ->
                val api = FakeUnixSocketApi(connecting = { throw ConnectionRefusedException("refused") })
                api.place(socketPath, kind)
                val log = RecordingListenLog()

                bind(api, log = log).refusal() shouldBe
                    IpcBindResult.Unavailable("something that is no socket lies at the path of the socket")

                api.kindOf(socketPath) shouldBe kind
                api.deleted shouldNotContain socketPath
                log.staleSockets shouldBe emptyList()
            }
        }

        test("that appears once the lock was taken is not deleted either") {
            val fake = FakeUnixSocketApi()
            val api = object : UnixSocketApi by fake {
                override fun lock(path: FilePath): AutoCloseable? {
                    fake.place(socketPath, FileKind.Other)
                    return fake.lock(path)
                }
            }

            val refusal = bind(api).refusal()

            refusal.shouldBeInstanceOf<IpcBindResult.Unavailable>()
            fake.deleted shouldNotContain socketPath
            fake.locked shouldBe emptySet()
        }
    }

    context("a staging directory that cannot be removed") {
        test("is reported for the socket and the directory after both were tried") {
            val fake = FakeUnixSocketApi()
            val api = object : UnixSocketApi by fake {
                override fun delete(path: FilePath) {
                    if (path.startsWith(stagingDirectory)) throw IOException("busy")
                    fake.delete(path)
                }
            }
            val log = RecordingListenLog()

            bind(api, log = log).shouldBeInstanceOf<ListenOutcome.Listening>()

            log.closeFailures shouldBe listOf(CloseStep.StagedSocket, CloseStep.StagingDirectory)
        }
    }

    context("a failing bind") {
        test("reports an address in use and any other problem without its message") {
            val inUse = FakeUnixSocketApi(bindFailure = AddressInUseException("in use"))
            bind(inUse).refusal() shouldBe IpcBindResult.AddressInUse
            bind(FakeUnixSocketApi(bindFailure = IOException("broken /etc/passwd"))).refusal() shouldBe unexplained
        }
    }
})
