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

package com.davils.konnect.ipc.core.transport.unix

import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.io.IOException

/**
 * A call of the operating system that failed with the error number [code], such as `EACCES`.
 *
 * The Unix bindings of Kotlin/Native throw it, so the error number reaches the [com.davils.konnect.ipc.core.connection.IpcSystemError]
 * of a failure. Its message is constant text and never quotes a path or a name.
 *
 * @property code the error number of the operating system, above zero.
 * @param message which call failed, in constant text.
 * @since 2.0.0
 */
@DavilsInternal
public class SystemCallException(public val code: Long, message: String) : IOException(message)
