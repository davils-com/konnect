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

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val STATUS: String = "status"
private const val IDS: String = "Uid:"
private const val EFFECTIVE: Int = 2
private const val OWNER_ID: String = "unix:uid"
private const val NAMELESS: String = "?"
private val blanks: Regex = Regex("\\s+")

internal class ProcessUser(
    private val process: Path = Path.of("/proc/self"),
    private val reported: () -> String? = ::reportedUser,
    private val launched: () -> String? = ::launchedUser,
) {
    fun name(): String {
        val id = effectiveId() ?: return (reported() ?: launchedName()).orEmpty()
        return ownerOf(id) ?: launchedName() ?: id.toString()
    }

    private fun effectiveId(): Int? {
        val lines = readOrNull { Files.readAllLines(process.resolve(STATUS)) }.orEmpty()
        val line = lines.firstOrNull { line -> line.startsWith(IDS) } ?: return null
        val ids = line.split(blanks)
        val id = ids.getOrNull(EFFECTIVE).orEmpty()
        return id.toUIntOrNull()?.toInt()
    }

    private fun ownerOf(id: Int): String? = readOrNull {
        val isOwn = Files.getAttribute(process, OWNER_ID) == id
        Files.getOwner(process).name.takeIf { isOwn }
    }

    private fun launchedName(): String? = launched()?.takeUnless { name -> name.isBlank() || name == NAMELESS }
}

private fun reportedUser(): String? {
    val information = ProcessHandle.current().info()
    return information.user().orElse(null)
}

private fun launchedUser(): String? = System.getProperty("user.name")

private inline fun <T> readOrNull(read: () -> T): T? = try {
    read()
} catch (_: IOException) {
    null
} catch (_: UnsupportedOperationException) {
    null
}
