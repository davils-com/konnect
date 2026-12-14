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

package com.davils.konnect.ipc.core.transport.windows

import com.davils.konnect.ipc.core.transport.NativeResult
import com.davils.kore.core.annotation.DavilsInternal

/**
 * The input and output of an open pipe handle.
 *
 * Every function returns the result of the operating system and never throws; a failure carries its Win32 error.
 *
 * @since 1.0.0
 */
@DavilsInternal
public interface PipeIoApi {
    /**
     * Reads at most [length] bytes into [target] from [offset], blocking until at least one arrived.
     *
     * @param handle the pipe.
     * @param target the bytes to fill.
     * @param offset where the bytes start in [target].
     * @param length the most bytes to read.
     * @return how many bytes were read, or the error.
     * @since 1.0.0
     */
    public fun read(handle: Long, target: ByteArray, offset: Int, length: Int): NativeResult

    /**
     * Writes [length] bytes of [source] from [offset]; `0` bytes write an empty message.
     *
     * @param handle the pipe.
     * @param source the bytes to write.
     * @param offset where the bytes start in [source].
     * @param length how many bytes to write.
     * @return how many bytes were written, or the error.
     * @since 1.0.0
     */
    public fun write(handle: Long, source: ByteArray, offset: Int, length: Int): NativeResult

    /**
     * Cancels every pending operation of [handle]; may be called from any thread.
     *
     * @param handle the pipe.
     * @return `0`, or the error.
     * @since 1.0.0
     */
    public fun cancel(handle: Long): NativeResult

    /**
     * Closes [handle].
     *
     * @param handle the pipe.
     * @return `0`, or the error.
     * @since 1.0.0
     */
    public fun close(handle: Long): NativeResult
}
