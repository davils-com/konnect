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

@file:OptIn(DavilsInternal::class, DavilsExperimental::class)

package com.davils.konnect.ipc.server

import com.davils.kollect.core.health.Health
import com.davils.kollect.core.health.HealthIndicator
import com.davils.kollect.core.health.ReasonCode
import com.davils.kollect.core.trace.Span
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.connection.IpcConnection
import com.davils.konnect.ipc.core.log.LogWriter
import com.davils.konnect.ipc.core.telemetry.traced
import com.davils.konnect.ipc.core.transport.IpcChannel
import com.davils.konnect.ipc.server.builder.IpcServerConfiguration
import com.davils.konnect.ipc.server.outcome.IpcAcceptResult
import com.davils.konnect.ipc.server.outcome.IpcBindResult
import com.davils.konnect.ipc.server.telemetry.HeldLog
import com.davils.konnect.ipc.server.telemetry.ServerLog
import com.davils.konnect.ipc.server.telemetry.ServerTelemetry
import com.davils.konnect.ipc.server.transport.AcceptOutcome
import com.davils.konnect.ipc.server.transport.IpcListener
import com.davils.konnect.ipc.server.transport.ListenOutcome
import com.davils.konnect.ipc.server.transport.ListenTransport
import com.davils.kore.core.annotation.DavilsExperimental
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.concurrency.AdmissionGate
import com.davils.kore.core.concurrency.Permit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * A server of local connections on a Unix domain socket or a Windows named pipe, created by [ipcServer].
 *
 * A server is bound once with [bind] and then hands out one connection per [accept]. Before a connection is handed
 * out, the user of its peer is checked against [IpcServerConfiguration.access]; a peer whose user may not connect or
 * cannot be read is refused, its connection is closed, the refusal is counted and published as
 * [IpcServerEvent.PeerRejected], and [accept] answers [IpcAcceptResult.PeerRejected]. At most
 * [IpcServerConfiguration.maxConnections] connections are open at the same time; an accept waits until a connection
 * is closed.
 *
 * On Unix, the socket is bound in a private staging directory next to its path, restricted there and only then moved
 * to its path in one atomic step, so its path never exists with more rights than configured. The directory of a named
 * address is created, must belong to the current user and is restricted; a socket left behind by a server that is
 * gone is replaced, a socket that answers is not. Since 2.1.0 a live server is never replaced, neither by a server
 * that binds at the same moment nor while it is too busy to answer: the socket reaches its path through a hard link
 * that fails when the name is taken, and a listening server holds an exclusive lock on the file `<socket>.lock` next
 * to its socket, created with the permissions `rw-------`, released by the operating system when the process ends and
 * left on disk by [close]. On Windows, the first instance of the pipe is created as the first instance of its name,
 * with a protected DACL for the allowed users only.
 *
 * The server reports through [IpcServerConfiguration.telemetry]: the families `konnect.ipc.connections.active`,
 * `konnect.ipc.connections` with the label `outcome` and `konnect.ipc.events.rejected`, each labelled with the
 * `address`, a span `ipc.accept` for every accept, the events of [IpcServerEvent] and, since 2.0.0, the records of the
 * child `server` of the logger of [com.davils.konnect.ipc.core.telemetry.IpcTelemetry.logging]: a refused bind and a
 * refused peer (Warn), the bind, the close and a socket left behind by a server that is gone and deleted (Info), a
 * part of the socket that could not be released (Warn) and every accepted peer (Trace); since 2.3.0 also an accept that
 * waits because every connection is taken (Warn) and every closed connection with the time it was open (Debug). A
 * refused peer and a wait are written at their first, second, fourth, eighth occurrence and so on, with the number of
 * occurrences, so a local process that connects again and again cannot flood the log. The logger is called only once
 * the lock of the server is released and what a bind or a close does is done. As a [HealthIndicator], it is Up until it
 * is closed.
 *
 * A server is safe to use from several coroutines.
 *
 * @property configuration how the server listens.
 * @since 1.0.0
 */
@OptIn(ExperimentalAtomicApi::class)
public class IpcServer internal constructor(
    public val configuration: IpcServerConfiguration,
    private val transport: ListenTransport,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : HealthIndicator {
    private val mutableState = MutableStateFlow(IpcServerState.Created)

    private val lifecycle = Mutex()

    private val listener = AtomicReference<IpcListener?>(null)

    private val slots = Semaphore(configuration.maxConnections)

    private val gate = AdmissionGate()

    private val telemetry = ServerTelemetry(configuration.address, configuration.telemetry)

    private val writer = LogWriter(configuration.telemetry.logging)

    private val log = ServerLog(writer, configuration.address)

    private val held = HeldLog(log)

    /**
     * Where the server is in its life.
     *
     * @since 1.0.0
     */
    public val state: StateFlow<IpcServerState> = mutableState.asStateFlow()

    /**
     * How many connections the server handed out that are still open.
     *
     * @since 1.0.0
     */
    public val openConnections: Int get() = telemetry.openConnections

    /**
     * How many times the logger of the server threw, a cancellation included, could not make its child, or was
     * skipped because it wrote through this server while it wrote; every such failure is contained.
     *
     * @since 2.0.0
     */
    public val loggingFailures: Long get() = writer.failureCount

    /**
     * Binds the server to its address, once.
     *
     * @return [IpcBindResult.Bound], [IpcBindResult.AlreadyBound] for a server that listens already,
     *   [IpcBindResult.Closed] for a closed server, or why the address could not be bound.
     * @since 1.0.0
     */
    public suspend fun bind(): IpcBindResult {
        held.hold()
        val result = try {
            lifecycle.withLock { locked() }
        } finally {
            held.release()
        }
        log.bound(result)
        return result
    }

    /**
     * Waits for the next peer, checks it and hands out its connection.
     *
     * The call suspends while every connection is taken and until a peer connects. Cancelling it gives up the wait
     * and keeps the server listening.
     *
     * @return the connection of a peer that may connect, [IpcAcceptResult.PeerRejected] for a peer that may not,
     *   [IpcAcceptResult.NotListening] for a server that is not bound or was closed, or [IpcAcceptResult.Failed].
     * @since 1.0.0
     */
    public suspend fun accept(): IpcAcceptResult {
        val result = handedOut()
        var isLogged = false
        try {
            log.accepted(result)
            isLogged = true
        } finally {
            if (!isLogged) dropped(result)
        }
        return result
    }

    /**
     * Stops listening for good and removes the socket of the server; connections that were handed out stay open.
     * Closing it again does nothing.
     *
     * @since 1.0.0
     */
    public fun close() {
        if (shut()) reportClosed()
    }

    /**
     * Suspends until the server is closed and every connection it handed out is closed again, so a shutdown can let
     * the open connections finish after [close]; no connection is handed out once [close] returned.
     *
     * It returns at once for a closed server without open connections and waits for [close] while the server is
     * listening. The server keeps no timer of its own: a caller that cannot wait indefinitely wraps the call in
     * `withTimeoutOrNull`. Cancelling it ends the wait and changes nothing.
     *
     * @since 1.2.0
     */
    public suspend fun awaitIdle() {
        gate.awaitIdle()
    }

    /**
     * Tells whether the server still serves.
     *
     * @return [Health.Up] until the server is closed, then Down.
     * @since 1.0.0
     */
    override suspend fun check(): Health {
        if (state.value != IpcServerState.Closed) return Health.Up
        return Health.down(ReasonCode.Reported)
    }

    /**
     * Shows the address and the state.
     *
     * @return the server as text.
     * @since 1.0.0
     */
    override fun toString(): String = "IpcServer(${configuration.address}, ${state.value})"

    internal fun shut(): Boolean {
        held.hold()
        var isShut = false
        try {
            isShut = closedNow()
            return isShut
        } finally {
            if (!isShut) held.release()
        }
    }

    internal fun reportClosed() {
        held.release()
        log.closed()
    }

    private fun closedNow(): Boolean {
        val previous = mutableState.getAndUpdate { IpcServerState.Closed }
        if (previous == IpcServerState.Closed) return false
        gate.close()
        listener.exchange(null)?.close()
        telemetry.emit { IpcServerEvent.Closed(configuration.address) }
        return true
    }

    private fun dropped(result: IpcAcceptResult) {
        if (result is IpcAcceptResult.Accepted) result.connection.close()
    }

    private suspend fun locked(): IpcBindResult = when (state.value) {
        IpcServerState.Closed -> IpcBindResult.Closed
        IpcServerState.Listening -> IpcBindResult.AlreadyBound
        IpcServerState.Created -> listen()
    }

    private suspend fun handedOut(): IpcAcceptResult {
        val current = listener.load() ?: return IpcAcceptResult.NotListening
        acquireSlot()
        var isHandedOver = false
        try {
            val admitted = gate.tryEnter()?.let { permit -> admittedWith(current, permit) }
            val result = admitted ?: IpcAcceptResult.NotListening
            isHandedOver = result is IpcAcceptResult.Accepted
            return result
        } finally {
            if (!isHandedOver) slots.release()
        }
    }

    private suspend fun acquireSlot() {
        if (slots.tryAcquire()) return
        val limit = configuration.maxConnections
        if (openConnections >= limit) log.limitReached(limit)
        slots.acquire()
    }

    private suspend fun listen(): IpcBindResult {
        val outcome = transport.listen(
            address = configuration.address,
            access = configuration.access,
            bufferSize = configuration.bufferSize,
            log = held,
        )
        return when (outcome) {
            is ListenOutcome.Refused -> outcome.result
            is ListenOutcome.Listening -> listening(outcome.listener)
        }
    }

    private fun listening(bound: IpcListener): IpcBindResult {
        listener.store(bound)
        if (!mutableState.compareAndSet(expect = IpcServerState.Created, update = IpcServerState.Listening)) {
            listener.store(null)
            bound.close()
            return IpcBindResult.Closed
        }
        telemetry.emit { IpcServerEvent.Bound(configuration.address) }
        return IpcBindResult.Bound
    }

    private suspend fun admittedWith(current: IpcListener, permit: Permit): IpcAcceptResult {
        var isHandedOver = false
        try {
            val span = telemetry.startAccept()
            val result = span.traced { admitted(current.accept(), span, permit) }
            isHandedOver = result is IpcAcceptResult.Accepted
            return result
        } finally {
            if (!isHandedOver) permit.close()
        }
    }

    private fun admitted(outcome: AcceptOutcome, span: Span, permit: Permit): IpcAcceptResult = when (outcome) {
        is AcceptOutcome.Refused -> outcome.result
        is AcceptOutcome.Accepted -> checked(outcome.channel, span, permit)
    }

    private fun checked(channel: IpcChannel, span: Span, permit: Permit): IpcAcceptResult {
        val peer = channel.peer
        if (!configuration.access.permits(user = peer.user, currentUser = transport.currentUser)) {
            channel.close()
            telemetry.rejected(peer, span)
            return IpcAcceptResult.PeerRejected(peer)
        }
        val opened = timeSource.markNow()
        val connection = IpcConnection(
            channel = channel,
            bufferSize = configuration.bufferSize,
            onClose = { released(peer = peer, permit = permit, opened = opened) },
        )
        telemetry.opened(peer)
        return IpcAcceptResult.Accepted(connection)
    }

    private fun released(peer: IpcPeer, permit: Permit, opened: TimeMark) {
        val openFor = opened.elapsedNow()
        telemetry.closed()
        permit.close()
        slots.release()
        log.disconnected(peer = peer, openFor = openFor)
    }
}
