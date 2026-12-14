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

package com.davils.konnect.ipc.core.fixture

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.PathStyle
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.core.address.IpcName

internal const val HELPER_NAME: String = "helper"

internal val HELPER: IpcAddress = IpcAddress.Named(IpcName(HELPER_NAME))

internal val ROOT: FilePath = FilePath.parse("/", PathStyle.Posix)

internal val SOCKET_PATH: FilePath = ROOT.resolve("run").resolve("konnect.sock")
