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

package com.davils.konnect.ipc.core.log

import com.davils.kore.core.failure.isolated
import com.davils.kore.core.validation.Validatable
import com.davils.kore.core.validation.ValidationScope
import com.davils.kore.kheck.Logger

/**
 * The logging of the clients, servers and HTTP engines over IPC, declared in the `logging { }` block of
 * [com.davils.konnect.ipc.core.telemetry.IpcTelemetryBuilder].
 *
 * Each instance writes to its own child of [logger], made once when the instance is created: `client` for an IPC
 * client, `server` for an IPC server and `http` for the HTTP engines over IPC. Messages are constant sentences;
 * addresses, paths and the identities of peers appear only as values of fields, cut to
 * [com.davils.konnect.ipc.core.Limits.MAX_LOGGED_TEXT_LENGTH]. Nothing is logged per request, exchange, read or
 * write; what a peer, a server or the transport can repeat is written at most at its first, second, fourth, eighth
 * occurrence since the instance was created and so on, with the number of occurrences.
 *
 * A record of a disabled level costs one level check and allocates nothing on every path that runs per call or per
 * connection. A record of the transport that a server holds back while it binds or closes, a deleted stale socket or a
 * part of its socket it could not release, allocates one entry while its level is enabled. A server notes when it
 * opened a connection, one small object per connection, whatever the level is.
 *
 * A logger that throws, a cancellation included, is contained and counted in the `loggingFailures` of the instance
 * and never changes what the instance does. As everywhere Kore's `isolated` contains foreign code, a
 * `VirtualMachineError` or an `InterruptedException` of the logger passes through, and a logger that blocks blocks
 * the thread that writes; the logger is called only once the locks of Konnect are released and the work that closes
 * or stops something is done.
 *
 * A logger must not send its records through an HTTP engine over IPC that logs to it. The engine connects while it
 * holds the slot of the connection, so a logger that blocks holds that slot as well, and a logger that waits for the
 * same engine waits forever once every slot is held.
 *
 * Instances are immutable and safe to share between threads.
 *
 * @property logger the logger the records go to; [Logger.None] writes nothing.
 * @property failures how much of failures the log shows.
 * @since 2.0.0
 */
public class IpcLogging internal constructor(
    public val logger: Logger,
    public val failures: FailureLogging,
) : Validatable {
    private val fields: List<Any>
        get() = listOf(logger, failures)

    private val loggerName: String
        get() = isolated { logger.name.toString() }.getOrDefault(UNNAMED)

    /**
     * Checks nothing: every logger and every setting is valid.
     *
     * @receiver the validation that collects the violations.
     * @since 2.0.0
     */
    override fun ValidationScope.validate(): Unit = Unit

    /**
     * Tells whether [other] holds the same logger and the same settings.
     *
     * @param other the object to compare with.
     * @return true if [other] holds the same settings.
     * @since 2.0.0
     */
    override fun equals(other: Any?): Boolean = other is IpcLogging && fields == other.fields

    /**
     * Returns a hash consistent with [equals].
     *
     * @return the hash.
     * @since 2.0.0
     */
    override fun hashCode(): Int = fields.hashCode()

    /**
     * Shows the name of the logger, or `?` if the logger cannot tell it, and the settings.
     *
     * @return the settings as text.
     * @since 2.0.0
     */
    override fun toString(): String = "IpcLogging(logger=$loggerName, failures=$failures)"

    /**
     * The logging of an instance that declares none.
     *
     * @since 2.0.0
     */
    public companion object {
        private const val UNNAMED: String = "?"

        /**
         * The logging of an instance that declares none: it writes nothing.
         *
         * @since 2.0.0
         */
        public val None: IpcLogging = IpcLogging(logger = Logger.None, failures = FailureLogging.Type)
    }
}
