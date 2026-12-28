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

package com.davils.konnect.ipc.core.transport.windows

import com.davils.konnect.ipc.core.IpcPlatform
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import platform.windows.GetCurrentProcessId
import kotlin.uuid.Uuid

private const val BUFFER: Int = 4096
private const val MESSAGE: String = "hello over a native pipe"
private const val SID_PREFIX: String = "S-1-"
private const val ADMINISTRATORS: String = "S-1-5-32-544"

class WindowsNamedPipeApiTest : FunSpec({
    val api = WindowsNamedPipeApi
    val processId = GetCurrentProcessId().toLong()

    context("the identity of a process") {
        test("is the security identifier of its user") {
            val target = CharArray(BUFFER)

            val written = api.processUserSid(processId, target)

            written.isSuccess.shouldBeTrue()
            target.concatToString(0, written.value.toInt()) shouldStartWith SID_PREFIX
        }

        test("fails when the buffer leaves no room for the terminator") {
            val written = api.processUserSid(processId, CharArray(1))

            written.errorCode shouldBe INSUFFICIENT_BUFFER
        }

        test("refuses an identifier beyond the range of a process") {
            api.processUserSid(-1L, CharArray(BUFFER)).errorCode shouldBe INVALID_PARAMETER
        }
    }

    context("a pipe") {
        test("connects a client, carries bytes and names both processes") {
            val path = pipePath()
            val server = api.createServer(path, descriptor(api, processId), BUFFER, isFirstInstance = true).value
            val client = api.open(path).value
            val bytes = MESSAGE.encodeToByteArray()
            val target = ByteArray(BUFFER)

            api.awaitClient(server).errorCode shouldBe Win32Error.PIPE_CONNECTED
            api.write(client, source = bytes, offset = 0, length = bytes.size).value shouldBe bytes.size.toLong()
            val read = api.read(server, target = target, offset = 0, length = target.size).value.toInt()

            target.decodeToString(0, read) shouldBe MESSAGE
            api.clientProcessId(server).value shouldBe processId
            api.serverProcessId(client).value shouldBe processId
            api.close(client).isSuccess.shouldBeTrue()
            val broken = api.read(server, target = target, offset = 0, length = target.size)
            broken.errorCode shouldBe Win32Error.BROKEN_PIPE
            api.close(server).isSuccess.shouldBeTrue()
        }

        test("belongs to the user of its server or to the administrators") {
            val path = pipePath()
            val server = api.createServer(path, descriptor(api, processId), BUFFER, isFirstInstance = true).value
            val client = api.open(path).value
            val target = CharArray(BUFFER)

            val written = api.pipeOwnerSid(client, target)

            written.isSuccess.shouldBeTrue()
            val owner = target.concatToString(0, written.value.toInt())
            (owner == sidOf(api, processId) || owner == ADMINISTRATORS).shouldBeTrue()
            api.pipeOwnerSid(0L, target).isSuccess.shouldBeFalse()
            api.pipeOwnerSid(client, CharArray(1)).errorCode shouldBe INSUFFICIENT_BUFFER
            api.close(client).isSuccess.shouldBeTrue()
            api.close(server).isSuccess.shouldBeTrue()
        }

        test("refuses a second first instance of one name") {
            val path = pipePath()
            val server = api.createServer(path, descriptor(api, processId), BUFFER, isFirstInstance = true).value

            val second = api.createServer(path, descriptor(api, processId), BUFFER, isFirstInstance = true)

            second.errorCode shouldBe Win32Error.ACCESS_DENIED
            api.close(server).isSuccess.shouldBeTrue()
        }

        test("cannot be opened before a server created it") {
            api.open(pipePath()).errorCode shouldBe Win32Error.FILE_NOT_FOUND
        }

        test("refuses an invalid descriptor, buffer, range or timeout") {
            val target = ByteArray(BUFFER)

            api.createServer(pipePath(), "not sddl", BUFFER, isFirstInstance = true).isSuccess.shouldBeFalse()
            api.createServer(pipePath(), "D:P", 0, isFirstInstance = true).errorCode shouldBe INVALID_PARAMETER
            api.read(0L, target = target, offset = BUFFER, length = 1).errorCode shouldBe INVALID_PARAMETER
            api.write(0L, source = target, offset = -1, length = 1).errorCode shouldBe INVALID_PARAMETER
            api.waitAvailable(pipePath(), -1).errorCode shouldBe INVALID_PARAMETER
        }
    }

    context("the environment") {
        test("names the user and an absolute temporary directory") {
            val environment = IpcPlatform.environment

            environment.userName.isNotEmpty().shouldBeTrue()
            environment.temporaryDirectory.isAbsolute.shouldBeTrue()
            IpcPlatform.unixSockets shouldBe null
        }
    }
})

private const val INVALID_PARAMETER: Long = 87
private const val INSUFFICIENT_BUFFER: Long = 122

private fun pipePath(): String = """\\.\pipe\konnect-test-${Uuid.random().toHexString()}"""

private fun sidOf(api: NamedPipeApi, processId: Long): String {
    val target = CharArray(BUFFER)
    val written = api.processUserSid(processId, target)
    return target.concatToString(0, written.value.toInt())
}

private fun descriptor(api: NamedPipeApi, processId: Long): String = "D:P(A;;GA;;;${sidOf(api, processId)})"
