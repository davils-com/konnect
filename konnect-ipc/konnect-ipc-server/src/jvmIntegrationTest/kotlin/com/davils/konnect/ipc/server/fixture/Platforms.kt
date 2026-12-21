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

package com.davils.konnect.ipc.server.fixture

import com.davils.knot.platform.Host
import com.davils.knot.platform.HostSystem

private val unixSystems: Set<HostSystem> = setOf(HostSystem.Linux, HostSystem.MacOs, HostSystem.FreeBsd)

private val hostSystem: HostSystem = Host.current.system

internal val isWindows: Boolean = hostSystem == HostSystem.Windows

internal val isUnix: Boolean = hostSystem in unixSystems

internal val isMacOs: Boolean = hostSystem == HostSystem.MacOs
