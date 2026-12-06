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

import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.failure.isolated
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import com.davils.kore.kheck.log
import com.davils.kore.kheck.record.LogEventBuilder
import java.util.concurrent.atomic.LongAdder

/**
 * Writes the records of one client, server or HTTP engine to its logger and contains every failure of the logger.
 *
 * It is the only way the IPC modules call a logger. A record is built only when its level is enabled, so a disabled
 * level costs one level check and allocates nothing. A logger that throws, a cancellation included, or that cannot
 * make a child, is contained and counted in [failureCount]. A record that the logger causes on the same thread while
 * it writes another one, through the same writer, is left out and counted, so a logger that writes through Konnect
 * never recurses. A `VirtualMachineError` or an `InterruptedException` of the logger passes through, as with Kore's
 * `isolated` everywhere.
 *
 * A writer is safe to use from several threads.
 *
 * @property settings the logging the writer follows.
 * @since 2.0.0
 */
@DavilsInternal
public class LogWriter(public val settings: IpcLogging) {
    private val failures: LongAdder = LongAdder()

    private val inside: ThreadLocal<Boolean> = ThreadLocal()

    /**
     * Whether the logging names a logger at all; false for [Logger.None], so a caller can skip the work of a record
     * that would go nowhere before it makes one.
     *
     * @since 2.0.0
     */
    public val isActive: Boolean = settings.logger !== Logger.None

    /**
     * How many times the logger threw, could not make a child, or was skipped because it wrote through this writer
     * while it wrote.
     *
     * @since 2.0.0
     */
    public val failureCount: Long get() = failures.sum()

    /**
     * Tells whether [logger] writes records of [level], so a caller can skip the work it does before a record, such as
     * holding it back; a logger that throws, a cancellation included, writes nothing, which is counted.
     *
     * @param logger the logger, a child of the logger of [settings].
     * @param level the level of the record.
     * @return whether [logger] writes records of [level].
     * @throws VirtualMachineError if the logger throws one; an `InterruptedException` passes on as well.
     * @since 2.0.0
     */
    public fun isEnabled(logger: Logger, level: LogLevel): Boolean {
        val enabled = isolated { logger.isEnabled(level) }
        return enabled.getOrElse {
            failed()
            false
        }
    }

    /**
     * Makes the child [name] of the logger of [settings], or [Logger.None] if the logger cannot make it, which is
     * counted.
     *
     * @param name the name of the child.
     * @return the child logger.
     * @since 2.0.0
     */
    public fun child(name: String): Logger {
        val created = isolated { settings.logger.child(name) }
        return created.getOrElse {
            failed()
            Logger.None
        }
    }

    /**
     * Writes the record [event] builds to [logger] at [level] if the level is enabled, and contains and counts every
     * failure of the logger.
     *
     * @param logger the logger, a child made by [child].
     * @param level the level of the record.
     * @param event adds the fields of the record and returns its message, a constant sentence.
     * @since 2.0.0
     */
    public inline fun write(logger: Logger, level: LogLevel, crossinline event: LogEventBuilder.() -> String) {
        if (!enter()) return failed()
        try {
            isolated { logger.log(level, event) }.onFailure { failed() }
        } finally {
            leave()
        }
    }

    @PublishedApi
    internal fun enter(): Boolean {
        if (inside.get() == true) return false
        inside.set(true)
        return true
    }

    @PublishedApi
    internal fun leave() {
        inside.set(false)
    }

    @PublishedApi
    internal fun failed() {
        failures.increment()
    }
}
