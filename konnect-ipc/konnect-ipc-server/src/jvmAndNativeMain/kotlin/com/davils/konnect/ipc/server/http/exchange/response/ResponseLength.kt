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

package com.davils.konnect.ipc.server.http.exchange.response

import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders

private const val CHUNKED: String = "chunked"

internal object ResponseLength {
    fun settled(headers: HeadersBuilder): Long? {
        val isChunked = headers[HttpHeaders.TransferEncoding].equals(CHUNKED, ignoreCase = true)
        if (isChunked) headers.remove(HttpHeaders.ContentLength)
        val declared = headers.getAll(HttpHeaders.ContentLength) ?: return null
        val length = lengthOf(declared) ?: refused(headers)
        headers[HttpHeaders.ContentLength] = length.toString()
        return length
    }

    fun checked(headers: HeadersBuilder, declared: Long?, actual: Long) {
        if (declared == null || declared == actual) return
        refused(headers)
    }

    private fun lengthOf(declared: List<String>): Long? {
        val texts = declared.toSet()
        val text = texts.singleOrNull().orEmpty()
        val isNumber = text.isNotEmpty() && text.all { character -> character in '0'..'9' }
        if (!isNumber) return null
        return text.toLongOrNull()
    }

    private fun refused(headers: HeadersBuilder): Nothing {
        headers.remove(HttpHeaders.ContentLength)
        throw ResponseLengthException()
    }
}
