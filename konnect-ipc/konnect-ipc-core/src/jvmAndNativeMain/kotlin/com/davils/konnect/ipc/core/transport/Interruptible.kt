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

package com.davils.konnect.ipc.core.transport

import com.davils.kore.core.annotation.DavilsInternal
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Runs the blocking [call] on [dispatcher] and suspends until it returns.
 *
 * On the JVM the thread of the call is interrupted when the caller is cancelled, which closes a channel of the JDK
 * that the call blocks on. On Kotlin/Native no thread is interrupted, so [call] must not block for long: the Unix
 * bindings there never wait for a busy server.
 *
 * @param T the type of the result.
 * @param dispatcher where the call runs, one meant for blocking work.
 * @param call the blocking work.
 * @return the result of [call].
 * @since 2.0.0
 */
@DavilsInternal
public expect suspend fun <T> interruptible(dispatcher: CoroutineDispatcher, call: () -> T): T
