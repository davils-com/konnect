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

private const val KIND_MASK: Int = 0xF000
private val kinds: Map<Int, FileKind> = mapOf(
    0x4000 to FileKind.Directory,
    0xC000 to FileKind.Socket,
    0xA000 to FileKind.SymbolicLink,
)

internal fun fileKindOf(mode: Int): FileKind = kinds[mode and KIND_MASK] ?: FileKind.Other
