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

/**
 * A connected Unix domain socket.
 *
 * Every function blocks the calling thread and may throw a [kotlinx.io.IOException]; a call on a closed socket throws
 * [SocketClosedException]. [close] may be called from any thread while another call blocks, and makes that call
 * return.
 *
 * @since 1.0.0
 */
@DavilsInternal
public interface UnixSocket {
    /**
     * Reads the name of the user the process on the other side runs as.
     *
     * @return the user name.
     * @throws kotlinx.io.IOException if the credentials cannot be read.
     * @throws UnsupportedOperationException if the platform offers no peer credentials.
     * @since 1.0.0
     */
    public fun peerUser(): String

    /**
     * Reads at most [length] bytes into [target] from [offset].
     *
     * @param target the bytes to fill.
     * @param offset where the bytes start in [target].
     * @param length how many bytes may be read, at least one.
     * @return how many bytes were read, or `-1` at the end of the stream.
     * @since 1.0.0
     */
    public fun read(target: ByteArray, offset: Int, length: Int): Int

    /**
     * Writes at most [length] bytes of [source] from [offset].
     *
     * @param source the bytes to write.
     * @param offset where the bytes start in [source].
     * @param length how many bytes may be written.
     * @return how many bytes were written.
     * @since 1.0.0
     */
    public fun write(source: ByteArray, offset: Int, length: Int): Int

    /**
     * Shuts the output down, so the other side reads its end.
     *
     * @since 1.0.0
     */
    public fun shutdownOutput()

    /**
     * Closes the socket and makes a call that blocks on it return.
     *
     * @since 1.0.0
     */
    public fun close()
}
