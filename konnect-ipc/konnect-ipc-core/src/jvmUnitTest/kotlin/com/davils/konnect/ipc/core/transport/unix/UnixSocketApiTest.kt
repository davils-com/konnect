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
import com.davils.katalog.files.PathStyle
import com.davils.katalog.files.Permissions
import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.io.IOException

private const val NOTHING: String = "not part of this test"

private fun earlierBinding(): UnixSocketApi = object : UnixSocketApi {
    override fun exists(path: FilePath): Boolean = error(NOTHING)

    override fun isWritable(path: FilePath): Boolean = error(NOTHING)

    override fun createDirectories(path: FilePath) {
        error(NOTHING)
    }

    override fun owner(path: FilePath): String = error(NOTHING)

    override fun restrict(path: FilePath, permissions: Permissions) {
        error(NOTHING)
    }

    override fun delete(path: FilePath) {
        error(NOTHING)
    }

    override fun move(source: FilePath, target: FilePath) {
        error(NOTHING)
    }

    override fun bind(path: FilePath): UnixServerSocket = error(NOTHING)

    override fun connect(path: FilePath): UnixSocket = error(NOTHING)
}

class UnixSocketApiTest : FunSpec({
    context("a binding written before files could be locked") {
        test("refuses every lock with a constant message, so no server binds without one") {
            val path = FilePath.parse("/run/konnect/a.sock.lock", PathStyle.Posix)

            val failure = shouldThrow<IOException> { earlierBinding().lock(path) }

            failure.message shouldBe "this binding cannot lock files"
        }
    }

    context("a binding written before files had a kind") {
        test("fails for every path instead of calling something a socket") {
            val path = FilePath.parse("/run/konnect/a.sock", PathStyle.Posix)

            shouldThrow<IOException> { earlierBinding().kindOf(path) }
        }
    }
})
