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

@file:OptIn(ExperimentalForeignApi::class)

package com.davils.konnect.ipc.core.transport.environment

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.posix.PATH_MAX
import platform.posix._CS_DARWIN_USER_TEMP_DIR
import platform.posix.confstr

internal actual fun userTemporaryDirectory(): String? = memScoped {
    val buffer = allocArray<ByteVar>(PATH_MAX)
    val length = confstr(_CS_DARWIN_USER_TEMP_DIR, buffer, PATH_MAX.convert())
    buffer.toKString().takeIf { length in 1uL..PATH_MAX.toULong() }
}
