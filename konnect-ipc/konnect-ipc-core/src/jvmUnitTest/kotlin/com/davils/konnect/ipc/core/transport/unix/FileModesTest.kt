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

import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val DIRECTORY: Int = 0x41C0
private const val SOCKET: Int = 0xC180
private const val LINK: Int = 0xA1FF
private const val FILE: Int = 0x8180
private const val FIFO: Int = 0x1180
private const val BLOCK_DEVICE: Int = 0x6180
private const val CHARACTER_DEVICE: Int = 0x2180

class FileModesTest : FunSpec({
    context("the kind of a file") {
        test("is read from its type and not from its permissions") {
            fileKindOf(DIRECTORY) shouldBe FileKind.Directory
            fileKindOf(SOCKET) shouldBe FileKind.Socket
            fileKindOf(LINK) shouldBe FileKind.SymbolicLink
            listOf(FILE, FIFO, BLOCK_DEVICE, CHARACTER_DEVICE, 0).forEach { mode ->
                fileKindOf(mode) shouldBe FileKind.Other
            }
        }
    }
})
