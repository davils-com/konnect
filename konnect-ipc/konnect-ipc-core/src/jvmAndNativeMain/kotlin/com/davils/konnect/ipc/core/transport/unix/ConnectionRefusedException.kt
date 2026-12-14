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
 * A connect refused because no socket listens at the path, such as a socket file a crashed server left behind.
 *
 * The platform bindings of [UnixSocketApi] throw it in place of the exceptions of their platform, so the clients and
 * servers of Konnect react the same on every target. Its message is constant text and never quotes a path.
 *
 * @param message what happened, in constant text.
 * @since 2.0.0
 */
@DavilsInternal
public class ConnectionRefusedException(message: String) : IOException(message)
