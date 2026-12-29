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

@file:OptIn(ExperimentalForeignApi::class, DavilsInternal::class)

package com.davils.konnect.ipc.core.transport.unix

import com.davils.katalog.files.FilePath
import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.cinterop.CArrayPointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.pollfd
import platform.posix.sockaddr
import platform.posix.socklen_t
import platform.posix.uid_t

internal expect fun openedSocket(): Int

internal expect fun acceptedSocket(socket: Int): Int

internal expect fun peerUserId(socket: Int): uid_t

internal expect fun openedWakePipe(): WakePipe

internal expect fun polled(watched: CArrayPointer<pollfd>, count: Int): Int

internal expect fun <T> addressed(path: FilePath, call: (CPointer<sockaddr>, socklen_t) -> T): T

internal expect fun fileLockCommand(): Int

internal expect fun modeOf(path: FilePath): Int?

internal expect fun linkModeOf(path: FilePath): Int?

internal expect fun changedMode(path: FilePath, mode: Int): Int

internal expect fun changedMode(descriptor: Int, mode: Int): Int

internal expect fun madeDirectory(path: FilePath, mode: Int): Int
