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

package com.davils.konnect.ipc.server.http.call

import com.davils.konnect.ipc.server.http.exchange.ExchangeWire
import com.davils.konnect.ipc.server.http.exchange.response.ResponseCopy
import com.davils.konnect.ipc.server.http.exchange.response.ResponseFraming
import com.davils.konnect.ipc.server.http.exchange.response.ResponseHead
import com.davils.konnect.ipc.server.http.exchange.response.ResponseLength
import com.davils.konnect.ipc.server.http.exchange.response.ResponseLengthException
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.engine.BaseApplicationResponse
import io.ktor.server.response.ResponseHeaders
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.io.IOException

internal class IpcApplicationResponse(call: IpcApplicationCall, private val wire: ExchangeWire) :
    BaseApplicationResponse(call) {
    private val values: HeadersBuilder = HeadersBuilder()

    private var statusCode: HttpStatusCode = HttpStatusCode.OK

    private var body: Job = CompletableDeferred(Unit)

    private var isKeptAlive: Boolean = false

    private var isComplete: Boolean = true

    private var mismatch: ResponseLengthException? = null

    val isReusable: Boolean get() = isKeptAlive && isComplete && !body.isCancelled

    val isMismatched: Boolean get() = mismatch != null

    var isHeadSent: Boolean = false
        private set

    override val headers: ResponseHeaders = IpcResponseHeaders(values)

    override fun setStatus(statusCode: HttpStatusCode) {
        this.statusCode = statusCode
    }

    override suspend fun responseChannel(): ByteWriteChannel {
        val length = matching { ResponseLength.settled(values) }
        val framing = sentHead()
        val sink = ByteChannel()
        val copy = wire.scope.async {
            matching { ResponseCopy.copy(framing = framing, length = length, body = sink, output = wire.output) }
        }
        copy.invokeOnCompletion { cause -> cause?.let(sink::cancel) }
        body = copy
        return sink
    }

    override suspend fun respondFromBytes(bytes: ByteArray) {
        checkLength(actual = bytes.size.toLong(), isBodySent = !wire.isHead)
        val framing = sentHead()
        if (framing.hasBody) wire.output.writeFully(bytes)
        wire.output.flush()
    }

    override suspend fun respondNoContent(content: OutgoingContent.NoContent) {
        checkLength(actual = 0L, isBodySent = !wire.isHead && statusCode != HttpStatusCode.NotModified)
        sentHead()
        wire.output.flush()
    }

    override suspend fun respondUpgrade(upgrade: OutgoingContent.ProtocolUpgrade) {
        ResponseHead.write(output = wire.output, status = statusCode, headers = values, closes = false)
        wire.output.flush()
        wire.upgrade()
        val context = wire.scope.coroutineContext
        val switched = upgrade.upgrade(
            input = wire.input,
            output = wire.output,
            engineContext = context,
            userContext = context,
        )
        switched.join()
    }

    override suspend fun respondOutgoingContent(content: OutgoingContent) {
        isComplete = false
        try {
            super.respondOutgoingContent(content)
            body.join()
        } catch (failure: IOException) {
            throw mismatch ?: failure
        }
        mismatch?.let { failure -> throw failure }
        isComplete = true
    }

    private fun checkLength(actual: Long, isBodySent: Boolean) {
        matching {
            val declared = ResponseLength.settled(values)
            if (isBodySent) ResponseLength.checked(headers = values, declared = declared, actual = actual)
        }
    }

    private inline fun <T> matching(action: () -> T): T = try {
        action()
    } catch (failure: ResponseLengthException) {
        mismatch = failure
        throw failure
    }

    private suspend fun sentHead(): ResponseFraming {
        val framing = ResponseFraming.of(wire.isHead, values)
        val isClosing = wire.isClosing || !framing.isDelimited || ResponseHead.closes(values)
        isKeptAlive = !isClosing
        isHeadSent = true
        ResponseHead.write(output = wire.output, status = statusCode, headers = values, closes = isClosing)
        return framing
    }
}
