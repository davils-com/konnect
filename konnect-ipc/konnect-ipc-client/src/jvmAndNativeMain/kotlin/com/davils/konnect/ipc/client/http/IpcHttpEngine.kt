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

@file:OptIn(InternalAPI::class, DavilsInternal::class)

package com.davils.konnect.ipc.client.http

import com.davils.konnect.ipc.client.IpcConnectResult
import com.davils.konnect.ipc.client.http.connection.ConnectionPool
import com.davils.konnect.ipc.client.http.connection.HttpConnection
import com.davils.konnect.ipc.client.http.exchange.BodyCopy
import com.davils.konnect.ipc.client.http.exchange.ChunkedBody
import com.davils.konnect.ipc.client.http.exchange.Framing
import com.davils.konnect.ipc.client.http.exchange.RequestWriter
import com.davils.konnect.ipc.client.http.exchange.ResponseReader
import com.davils.konnect.ipc.client.http.exchange.TimedInput
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.collection.immutableSet
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineCapability
import io.ktor.client.engine.callContext
import io.ktor.client.plugins.ConnectTimeoutException
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.SocketTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val NAME: String = "konnect-ipc-http"

/**
 * The engine [IpcHttp] creates: it sends every request as HTTP/1.1 over a connection of its connector and reads the
 * response from it.
 *
 * The engine keeps the connections of answered requests for the next ones while the server keeps them alive, uses at
 * most [IpcHttpConfig.maxConnections] connections at the same time and keeps at most
 * [IpcHttpConfig.maxIdleConnections] idle ones, each for at most [IpcHttpConfig.idleTimeout]. It supports the
 * `HttpTimeout` plugin and [IpcHttpUpgradeCapability].
 *
 * A request names the host of its address, with the port when it is not the one of the scheme, or the single `Host`
 * header the caller set instead. The header is sent as it was set and is never checked against the address, so a
 * caller that takes headers from an untrusted source removes it first. The headers that frame a request, such as
 * `Content-Length`, `Transfer-Encoding`, `Connection` and `Upgrade`, are always set by the engine.
 *
 * A request whose method or address holds a space or a control character is refused before anything is sent, because
 * it could add headers or a second request. Ktor encodes the path of an address and the parameters of its builder,
 * but neither the query of an address given as text nor what is set as encoded already, so a caller encodes those.
 *
 * Everything the server sends is untrusted: a head larger than [IpcHttpConfig.maxResponseHeadSize], a head or a chunk
 * that does not follow HTTP/1.1, an ambiguous or malformed length and a body that ends early fail the request with an
 * exception whose message is constant text and never quotes the response, and the connection is closed. A connection
 * whose server cannot be reached fails with an [IpcHttpConnectException]. The engine starts no threads of its own: it
 * runs on the dispatcher of its configuration.
 *
 * A body without a length ends when the server closes the connection; when the connection fails instead, reading the
 * body fails as well, so a body that was cut off by a failure is never taken for a complete one.
 *
 * Since 2.0.0, when its [IpcHttpConfig.connector] is an [com.davils.konnect.ipc.client.IpcClient], the engine writes
 * to the child `http` of the logger of the telemetry of that client: a connect that failed (Warn), written at the
 * first, second, fourth, eighth failure since the engine was created and so on, with the number of failures, and
 * its closing with the
 * number of idle connections it closed (Debug). Nothing is logged per request. With any other connector it logs
 * nothing.
 *
 * @property config the configuration of the engine.
 * @since 1.0.0
 */
public class IpcHttpEngine internal constructor(
    override val config: IpcHttpConfig,
    timeSource: TimeSource = TimeSource.Monotonic,
) : HttpClientEngineBase(NAME) {
    private val pool: ConnectionPool = ConnectionPool(
        maxIdle = config.maxIdleConnections,
        maxConnections = config.maxConnections,
        idleTimeout = config.idleTimeout,
        timeSource = timeSource,
    )

    private val writer: LogWriter = LogWriter(HttpLog.loggingOf(config.connector))

    private val log: HttpLog = HttpLog(writer)

    private val reader: ResponseReader = ResponseReader(config.maxResponseHeadSize)

    private val chunked: ChunkedBody = ChunkedBody(config.maxResponseHeadSize)

    /**
     * How many times the logger of the engine threw, a cancellation included, could not make its child, or was
     * skipped because it wrote through this engine while it wrote; every such failure is contained.
     *
     * @since 2.0.0
     */
    public val loggingFailures: Long get() = writer.failureCount

    /**
     * The capabilities the engine supports: `HttpTimeout` and [IpcHttpUpgradeCapability].
     *
     * @since 1.0.0
     */
    override val supportedCapabilities: Set<HttpClientEngineCapability<*>> =
        listOf(HttpTimeoutCapability, IpcHttpUpgradeCapability).immutableSet()

    /**
     * Sends the request [data] and reads the head of its response; the body is read while the caller reads it.
     *
     * @param data the request.
     * @return the response.
     * @throws IpcHttpConnectException if the connector made no connection.
     * @throws io.ktor.client.network.sockets.ConnectTimeoutException if no connection was free and open within the
     *   connect timeout of the request.
     * @throws io.ktor.client.plugins.SocketTimeoutException if the server sent nothing for longer than the socket
     *   timeout of the request.
     * @throws kotlinx.io.IOException if the connection failed or the server sent no valid response; the message never
     *   quotes what the server sent.
     * @throws IllegalArgumentException if the request carries a protocol upgrade of Ktor, more than one `Host`
     *   header, a host or a header with a line break, or a method or an address with a space or a control character.
     * @since 1.0.0
     */
    override suspend fun execute(data: HttpRequestData): HttpResponseData {
        val callContext = callContext()
        val timeouts = data.getCapabilityOrNull(HttpTimeoutCapability)
        val connection = acquire(data, timeouts?.connectTimeoutMillis)
        var isHandedOver = false
        try {
            val response = exchange(
                data = data,
                connection = connection,
                socketTimeout = timeouts?.socketTimeoutMillis,
                context = callContext,
            )
            isHandedOver = true
            return response
        } finally {
            discardUnless(isHandedOver, connection)
        }
    }

    /**
     * Closes the engine and its idle connections; a connection in use is closed when its request ends.
     *
     * @since 1.0.0
     */
    override fun close() {
        super.close()
        val idle = pool.closeAll()
        log.closed(idle)
    }

    private fun discardUnless(isHandedOver: Boolean, connection: HttpConnection) {
        if (isHandedOver) return
        pool.release(connection, isReusable = false)
    }

    private suspend fun acquire(data: HttpRequestData, limit: Long?): HttpConnection = try {
        leased(data, limit)
    } catch (failure: IpcHttpConnectException) {
        log.connectFailed(failure.result)
        throw failure
    }

    private suspend fun leased(data: HttpRequestData, limit: Long?): HttpConnection {
        if (limit == null) return pool.lease(::connected)
        return withTimeoutOrNull(limit.milliseconds) { pool.lease(::connected) } ?: throw ConnectTimeoutException(data)
    }

    private suspend fun connected(): HttpConnection {
        val result = config.connector.connect()
        val connected = result as? IpcConnectResult.Connected ?: throw IpcHttpConnectException(result)
        return HttpConnection(connected.connection, this)
    }

    private suspend fun exchange(
        data: HttpRequestData,
        connection: HttpConnection,
        socketTimeout: Long?,
        context: CoroutineContext,
    ): HttpResponseData {
        val requestTime = GMTDate()
        val upgrade = data.getCapabilityOrNull(IpcHttpUpgradeCapability)
        RequestWriter(connection, this).write(data, upgrade)
        val input = TimedInput.of(connection.input, socketTimeout) { SocketTimeoutException(data) }
        val head = reader.head(input)
        val framing = Framing.of(data.method, head)
        val isReusable = Framing.isReusable(framing, head)
        val length = head.contentLength ?: 0L
        val body = when (framing) {
            Framing.Raw -> {
                switched(connection, upgrade, context)
            }

            Framing.Empty -> {
                empty(connection, isReusable)
            }

            Framing.Length -> {
                decoded(connection, isReusable, context) { output ->
                    BodyCopy.exactly(input = input, output = output, length = length)
                }
            }

            Framing.Chunked -> {
                decoded(connection, isReusable, context) { output -> chunked.copy(input, output) }
            }

            Framing.UntilClose -> {
                decoded(connection, isReusable, context) { output ->
                    BodyCopy.untilClose(input, output)
                }
            }
        }
        return HttpResponseData(
            statusCode = head.status,
            requestTime = requestTime,
            headers = head.headers,
            version = head.version,
            body = body,
            callContext = context,
        )
    }

    private fun empty(connection: HttpConnection, isReusable: Boolean): ByteReadChannel {
        pool.release(connection, isReusable)
        return ByteReadChannel.Empty
    }

    private fun decoded(
        connection: HttpConnection,
        isReusable: Boolean,
        context: CoroutineContext,
        copy: suspend (ByteWriteChannel) -> Unit,
    ): ByteReadChannel {
        val body = ByteChannel()
        val copied = CompletableDeferred<Unit>()
        val copying = launch {
            copy(body)
            pool.release(connection, isReusable)
            body.flushAndClose()
            copied.complete(Unit)
        }
        copying.invokeOnCompletion { cause -> if (!copied.isCompleted) abandoned(connection, body, cause) }
        context.job.invokeOnCompletion { copying.cancel() }
        return body
    }

    private fun abandoned(connection: HttpConnection, body: ByteChannel, cause: Throwable?) {
        body.cancel(cause)
        pool.release(connection, isReusable = false)
    }

    private fun switched(
        connection: HttpConnection,
        upgrade: IpcHttpUpgrade?,
        context: CoroutineContext,
    ): ByteReadChannel {
        val writing = launch { upgrade?.let { switch -> written(connection, switch) } }
        context.job.invokeOnCompletion {
            writing.cancel()
            pool.release(connection, isReusable = false)
        }
        return connection.input
    }

    private suspend fun written(connection: HttpConnection, upgrade: IpcHttpUpgrade) {
        upgrade.input.collect { chunk -> connection.write(chunk.toByteArray()) }
        connection.closeOutput()
    }
}
