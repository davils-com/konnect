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

package com.davils.konnect.ipc.core.transport.environment

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.nio.file.FileSystems
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeText

private const val STRANGER: Int = 1_234_567
private const val UNSIGNED: String = "4294967294"
private const val BOB: String = "bob"
private const val ALICE: String = "alice"
private const val NAME: String = "Name:"
private val isPosix: Boolean = "unix" in FileSystems.getDefault().supportedFileAttributeViews()

@OptIn(ExperimentalPathApi::class)
private fun nameIn(status: String?, launched: String? = BOB, reported: String? = null): String {
    val process = createTempDirectory("konnect-process")
    try {
        status?.let { text -> process.resolve("status").writeText(text) }
        return ProcessUser(process = process, reported = { reported }, launched = { launched }).name()
    } finally {
        process.deleteRecursively()
    }
}

private fun statusOf(id: String): String = listOf(
    listOf(NAME, "java"),
    listOf("Uid:", "1", id, "3", "4"),
    listOf("Gid:", "1", "1", "1", "1"),
).joinToString(separator = "\n") { fields -> fields.joinToString(separator = "\t") }

class ProcessUserTest : FunSpec({
    context("the name of the user of the process").config(enabledIf = { isPosix }) {
        test("is the one the system knows for its effective id, whatever user.name says") {
            val directory = createTempDirectory("konnect-owner")
            val id = Files.getAttribute(directory, "unix:uid").toString()
            val owner = Files.getOwner(directory).name
            Files.delete(directory)

            nameIn(statusOf(id)) shouldBe owner
        }

        test("is the name the process was started with when the id is not the one of its directory") {
            nameIn(statusOf(STRANGER.toString())) shouldBe BOB
        }

        test("is the id when nothing knows a name, written as the JDK writes the one of a peer") {
            nameIn(statusOf(STRANGER.toString()), launched = "?") shouldBe STRANGER.toString()
            nameIn(statusOf(STRANGER.toString()), launched = " ") shouldBe STRANGER.toString()
            nameIn(statusOf(UNSIGNED), launched = null) shouldBe "-2"
        }

        test("is what the system reports without a process directory, then the name it was started with") {
            nameIn(status = null, reported = ALICE) shouldBe ALICE
            nameIn(status = null) shouldBe BOB
            nameIn(status = null, launched = null) shouldBe ""
            nameIn(status = "$NAME java", reported = ALICE) shouldBe ALICE
        }
    }
})
