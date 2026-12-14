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

import com.davils.kore.core.annotation.DavilsDsl
import com.davils.kore.core.dsl.ValidatingBuilder
import com.davils.kore.kheck.Logger

private const val SUBJECT: String = "ipc logging"

/**
 * Declares the logging of the clients, servers and HTTP engines over IPC, in the `logging { }` block of
 * [com.davils.konnect.ipc.core.telemetry.IpcTelemetryBuilder].
 *
 * Everything is safe by default: the logger is [Logger.None], which writes nothing, and failures are shown by their
 * type only.
 *
 * A builder is not thread-safe; it is used once, while the telemetry is declared.
 *
 * @since 2.0.0
 */
@DavilsDsl
public class IpcLoggingBuilder internal constructor() : ValidatingBuilder<IpcLogging>() {
    override val subject: String get() = SUBJECT

    /**
     * The logger the records go to, usually one the application takes from its kheck engine: [Logger.None] by
     * default.
     *
     * Every client, server and HTTP engine makes its child logger once, when it is created, and calls the logger on
     * the threads and coroutines that use it, never under a lock of Konnect. A logger that throws, a cancellation
     * included, is contained and counted in the `loggingFailures` of the instance. A logger that writes through the
     * same instance while it writes, on the same thread, is not called again for that record: the record is left out
     * and counted, so the two never recurse. As everywhere Kore's `isolated` contains foreign code, a
     * `VirtualMachineError` and an `InterruptedException` of the logger are not contained but passed on, the
     * interrupt flag set again, and a logger that blocks blocks the thread that writes.
     *
     * @throws IllegalStateException if the builder was evaluated already.
     * @since 2.0.0
     */
    public var logger: Logger = Logger.None
        set(value) {
            checkOpen()
            field = value
        }

    /**
     * How much of failures the log shows: [FailureLogging.Type] by default. [FailureLogging.Full] attaches the
     * failure, with its message and its stack, to the record.
     *
     * @throws IllegalStateException if the builder was evaluated already.
     * @since 2.0.0
     */
    public var failures: FailureLogging = FailureLogging.Type
        set(value) {
            checkOpen()
            field = value
        }

    override fun assemble(): IpcLogging = IpcLogging(logger = logger, failures = failures)
}
