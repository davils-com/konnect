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

package com.davils.konnect.ipc.client.http.fixture

import io.kotest.assertions.throwables.shouldThrow
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.request

internal fun answering(): BreakingAfterAnswer = BreakingAfterAnswer(answer(STATUS_OK, "Content-Length: 0"))

internal suspend fun refusalOf(url: String, block: HttpRequestBuilder.() -> Unit = {}): Pair<String?, String> {
    val channel = answering()
    val failure = shouldThrow<IllegalArgumentException> {
        channel.client().use { client -> client.request(url, block) }
    }
    return failure.message to channel.sent
}
