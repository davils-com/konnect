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

@file:OptIn(DavilsInternal::class)

package com.davils.konnect.testing.ipc

import com.davils.konnect.ipc.core.transport.NativeResult
import com.davils.konnect.ipc.core.transport.windows.NamedPipeApi
import com.davils.konnect.ipc.core.transport.windows.Win32Error
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.collection.immutableList
import com.davils.kore.core.collection.immutableMap
import com.davils.kore.core.concurrency.guard
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val FIRST_HANDLE: Long = 1_000L
private val patience: Duration = 5.seconds
private const val INSUFFICIENT_BUFFER: Long = 122

/**
 * Named pipes in memory that answer with the results they were given, for tests of the pipe transports on any
 * operating system.
 *
 * A call takes the next result queued for it and falls back to success otherwise: a new handle for a create or an
 * open, `0` for a wait, the whole length for a write. A read takes the next queued message, at most the length it
 * asks for, and fails with [readFailure] once there is none. With [isBlocking], a read without a message and a wait
 * for a client without a queued result block until [cancel] is called, at most five seconds, and then fail with
 * [Win32Error.OPERATION_ABORTED]. A security identifier that does not fit the buffer fails as the native library
 * does. It is safe to use from several threads.
 *
 * @param sids the security identifier of each process; [CURRENT_PROCESS] and [PEER_PROCESS] by default.
 * @param isBlocking whether a read without a message and a wait for a client without a queued result block.
 * @since 1.0.0
 */
@DavilsInternal
@OptIn(ExperimentalAtomicApi::class)
public class FakeNamedPipeApi(
    sids: Map<Long, String> = mapOf(CURRENT_PROCESS to CURRENT_SID, PEER_PROCESS to PEER_SID),
    private val isBlocking: Boolean = false,
) : NamedPipeApi {
    private val sids: Map<Long, String> = sids.immutableMap()

    private val lock = guard()

    private val unblocked = Signal()

    private val createdPipes: MutableList<FakeCreatedPipe> = ArrayList()

    private val createResults = ArrayDeque<Long>()

    private val awaitResults = ArrayDeque<Long>()

    private val openResults = ArrayDeque<Long>()

    private val waitResults = ArrayDeque<Long>()

    private val inbound = ArrayDeque<ByteArray>()

    private val writeResults = ArrayDeque<Long>()

    private val writtenPieces: MutableList<ByteArray> = ArrayList()

    private val cancelledHandles: MutableList<Long> = ArrayList()

    private val closedHandles: MutableList<Long> = ArrayList()

    private val emptyWriteCount = AtomicInt(0)

    private val nextHandle = AtomicLong(FIRST_HANDLE)

    /**
     * The encoded result of a read without a queued message; a broken pipe unless it is set.
     *
     * @since 1.0.0
     */
    public var readFailure: Long = -Win32Error.BROKEN_PIPE

    /**
     * The encoded process identifier the other side of every pipe reports; [PEER_PROCESS] unless it is set.
     *
     * @since 1.0.0
     */
    public var peerProcessId: Long = PEER_PROCESS

    /**
     * The security identifier of the owner of every pipe, or `null` for the user of [peerProcessId], who owns a pipe
     * of its own.
     *
     * @since 2.2.0
     */
    public var pipeOwner: String? = null

    /**
     * The server pipes that were created, in order.
     *
     * @since 1.0.0
     */
    public val created: List<FakeCreatedPipe> get() = lock.locked { createdPipes.immutableList() }

    /**
     * The bytes of every write that succeeded, in order.
     *
     * @since 1.0.0
     */
    public val written: List<ByteArray> get() = lock.locked { writtenPieces.immutableList() }

    /**
     * The handles that were cancelled, in order.
     *
     * @since 1.0.0
     */
    public val cancelled: List<Long> get() = lock.locked { cancelledHandles.immutableList() }

    /**
     * The handles that were closed, in order.
     *
     * @since 1.0.0
     */
    public val closed: List<Long> get() = lock.locked { closedHandles.immutableList() }

    /**
     * How many writes of no bytes, which close the output of a pipe, there were.
     *
     * @since 1.0.0
     */
    public val emptyWrites: Int get() = emptyWriteCount.load()

    /**
     * Queues the encoded result of the next create.
     *
     * @param result the encoded result.
     * @since 1.0.0
     */
    public fun queueCreate(result: Long) {
        lock.locked { createResults += result }
    }

    /**
     * Queues the encoded result of the next wait for a client.
     *
     * @param result the encoded result.
     * @since 1.0.0
     */
    public fun queueAwait(result: Long) {
        lock.locked { awaitResults += result }
    }

    /**
     * Queues the encoded result of the next open.
     *
     * @param result the encoded result.
     * @since 1.0.0
     */
    public fun queueOpen(result: Long) {
        lock.locked { openResults += result }
    }

    /**
     * Queues the encoded result of the next wait for a free instance.
     *
     * @param result the encoded result.
     * @since 1.0.0
     */
    public fun queueWait(result: Long) {
        lock.locked { waitResults += result }
    }

    /**
     * Queues a message the next read returns.
     *
     * @param bytes the message.
     * @since 1.0.0
     */
    public fun queueInbound(bytes: ByteArray) {
        val copy = bytes.copyOf()
        lock.locked { inbound += copy }
    }

    /**
     * Queues the encoded result of the next write.
     *
     * @param result the encoded result; a positive count writes that many bytes.
     * @since 1.0.0
     */
    public fun queueWrite(result: Long) {
        lock.locked { writeResults += result }
    }

    override fun createServer(
        path: String,
        securityDescriptor: String,
        bufferSize: Int,
        isFirstInstance: Boolean,
    ): NativeResult {
        val pipe = FakeCreatedPipe(path, securityDescriptor, isFirstInstance)
        lock.locked { createdPipes += pipe }
        val result = polled(createResults) ?: nextHandle.fetchAndAdd(1L)
        return NativeResult.fromEncoded(result)
    }

    override fun awaitClient(handle: Long): NativeResult {
        val result = polled(awaitResults) ?: blocked()
        return NativeResult.fromEncoded(result)
    }

    override fun open(path: String): NativeResult {
        val result = polled(openResults) ?: nextHandle.fetchAndAdd(1L)
        return NativeResult.fromEncoded(result)
    }

    override fun waitAvailable(path: String, timeoutMillis: Int): NativeResult {
        val result = polled(waitResults) ?: 0L
        return NativeResult.fromEncoded(result)
    }

    override fun read(handle: Long, target: ByteArray, offset: Int, length: Int): NativeResult {
        val next = polled(inbound) ?: return NativeResult.fromEncoded(failedRead())
        val count = minOf(a = next.size, b = length)
        val _ = next.copyInto(destination = target, destinationOffset = offset, endIndex = count)
        return NativeResult.success(count.toLong())
    }

    override fun write(handle: Long, source: ByteArray, offset: Int, length: Int): NativeResult {
        if (length == 0) emptyWriteCount += 1
        val result = polled(writeResults) ?: length.toLong()
        if (result <= 0) return NativeResult.fromEncoded(result)
        val bytes = source.copyOfRange(fromIndex = offset, toIndex = offset + result.toInt())
        lock.locked { writtenPieces += bytes }
        return NativeResult.success(result)
    }

    override fun cancel(handle: Long): NativeResult {
        lock.locked { cancelledHandles += handle }
        unblocked.raise()
        return NativeResult.success(0L)
    }

    override fun close(handle: Long): NativeResult {
        lock.locked { closedHandles += handle }
        return NativeResult.success(0L)
    }

    override fun clientProcessId(handle: Long): NativeResult = NativeResult.fromEncoded(peerProcessId)

    override fun serverProcessId(handle: Long): NativeResult = NativeResult.fromEncoded(peerProcessId)

    override fun pipeOwnerSid(handle: Long, target: CharArray): NativeResult {
        val owner = pipeOwner ?: return processUserSid(peerProcessId, target)
        return copiedSid(owner, target)
    }

    override fun processUserSid(processId: Long, target: CharArray): NativeResult {
        val sid = sids[processId] ?: return NativeResult.failure(Win32Error.ACCESS_DENIED)
        return copiedSid(sid, target)
    }

    private fun copiedSid(sid: String, target: CharArray): NativeResult {
        if (sid.length > target.size) return NativeResult.failure(INSUFFICIENT_BUFFER)
        val _ = sid.toCharArray(destination = target)
        return NativeResult.success(sid.length.toLong())
    }

    private fun <T> polled(queue: ArrayDeque<T>): T? = lock.locked { queue.removeFirstOrNull() }

    private fun failedRead(): Long {
        if (!isBlocking) return readFailure
        return blocked()
    }

    private fun blocked(): Long {
        if (isBlocking) unblocked.await(patience)
        return -Win32Error.OPERATION_ABORTED
    }

    /**
     * The processes and users of a fake.
     *
     * @since 1.0.0
     */
    public companion object {
        /**
         * The process of the test, `100`.
         *
         * @since 1.0.0
         */
        public const val CURRENT_PROCESS: Long = 100L

        /**
         * The process on the other side of every pipe, `200`.
         *
         * @since 1.0.0
         */
        public const val PEER_PROCESS: Long = 200L

        /**
         * The user of [CURRENT_PROCESS].
         *
         * @since 1.0.0
         */
        public const val CURRENT_SID: String = "S-1-5-21-1-2-3-1001"

        /**
         * The user of [PEER_PROCESS].
         *
         * @since 1.0.0
         */
        public const val PEER_SID: String = "S-1-5-21-1-2-3-1002"
    }
}
