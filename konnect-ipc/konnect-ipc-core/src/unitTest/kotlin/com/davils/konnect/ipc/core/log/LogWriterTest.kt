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

package com.davils.konnect.ipc.core.log

import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.fixture.ALICE
import com.davils.konnect.ipc.core.fixture.ALICE_PROCESS
import com.davils.konnect.ipc.core.fixture.BrokenLogger
import com.davils.konnect.ipc.core.fixture.RecordingLogger
import com.davils.konnect.ipc.core.fixture.ThrowingLevelLogger
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.kheck.LogLevel
import com.davils.kore.kheck.Logger
import com.davils.kore.kheck.record.LogValue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException

private const val MESSAGE: String = "Something happened"
private const val INNER: String = "Something happened inside"
private const val BROKEN: String = "broken"
private const val CHILD: String = "server"
private const val CUT: String = "[cut]"
private const val TYPE_KEY: String = "error.type"
private const val USER_KEY: String = "konnect.ipc.peer.user"
private const val PROCESS_KEY: String = "konnect.ipc.peer.process_id"
private val throwers: List<() -> Throwable> = listOf(
    { IllegalStateException(BROKEN) },
    { CancellationException(BROKEN) },
)

private fun writerOf(logger: Logger, failures: FailureLogging = FailureLogging.Type): LogWriter {
    val telemetry = ipcTelemetry {
        logging {
            this.logger = logger
            this.failures = failures
        }
    }
    return LogWriter(telemetry.logging)
}

private fun LogWriter.message(logger: Logger, level: LogLevel = LogLevel.Info) {
    write(logger, level) { MESSAGE }
}

private fun buildsAtDisabledLevel(writer: LogWriter): Int {
    var built = 0
    writer.write(writer.child(CHILD), LogLevel.Warn) {
        built += 1
        MESSAGE
    }
    return built
}

private fun writeThroughOwnWriter() {
    var writer: LogWriter? = null
    var child: Logger = Logger.None
    val logger = RecordingLogger { record ->
        if (record.message == MESSAGE) writer?.write(child, LogLevel.Info) { INNER }
    }
    val active = writerOf(logger)
    writer = active
    child = active.child(CHILD)

    active.message(child)
    active.message(child)

    logger.messages shouldBe listOf(MESSAGE, MESSAGE)
    active.failureCount shouldBe 2L
}

class LogWriterTest : FunSpec({
    context("a record") {
        test("goes to the child of the logger at its level") {
            val logger = RecordingLogger()
            val writer = writerOf(logger)

            writer.message(writer.child(CHILD), LogLevel.Warn)

            val record = logger.single(MESSAGE)
            record.level shouldBe LogLevel.Warn
            record.logger shouldBe "app.server"
            writer.failureCount shouldBe 0L
        }

        test("of a disabled level or of no logger is never built") {
            val off = RecordingLogger(threshold = LogLevel.Error)
            val built = buildsAtDisabledLevel(writerOf(off))
            LogWriter(IpcLogging.None).message(Logger.None)

            built shouldBe 0
            off.records shouldBe emptyList()
        }
    }

    context("the level of a logger") {
        test("tells whether the logger writes it") {
            val logger = RecordingLogger(threshold = LogLevel.Warn)
            val writer = writerOf(logger)
            val child = writer.child(CHILD)

            writer.isEnabled(child, LogLevel.Error) shouldBe true
            writer.isEnabled(child, LogLevel.Info) shouldBe false
            writer.failureCount shouldBe 0L
        }

        test("of a logger that throws is disabled, even with a cancellation, which is counted") {
            throwers.forEach { failure ->
                val writer = writerOf(RecordingLogger())

                writer.isEnabled(ThrowingLevelLogger(failure), LogLevel.Info) shouldBe false

                writer.failureCount shouldBe 1L
                currentCoroutineContext().isActive shouldBe true
            }
        }
    }

    context("a logger that throws") {
        test("is contained and counted, even with a cancellation") {
            throwers.forEach { failure ->
                val writer = writerOf(BrokenLogger(failure))

                val child = writer.child(CHILD)
                writer.message(BrokenLogger(failure))

                child shouldBeSameInstanceAs Logger.None
                writer.failureCount shouldBe 2L
                currentCoroutineContext().isActive shouldBe true
            }
        }
    }

    context("a logger that writes through its own writer") {
        test("is not called again for that record, which is counted") {
            writeThroughOwnWriter()
        }
    }

    context("a failure") {
        test("is shown by its type, or with its message and stack on opt-in") {
            val logger = RecordingLogger()
            val cause = IllegalStateException(BROKEN)
            val typed = writerOf(logger)
            val full = writerOf(logger, FailureLogging.Full)

            listOf(typed, full).forEach { writer ->
                writer.write(logger, LogLevel.Warn) {
                    failure(cause, writer.settings)
                    MESSAGE
                }
            }

            val (type, whole) = logger.of(MESSAGE)
            type.text(TYPE_KEY) shouldBe "IllegalStateException"
            type.cause.shouldBeNull()
            whole.text(TYPE_KEY) shouldBe "IllegalStateException"
            whole.cause shouldBeSameInstanceAs cause
        }

        test("of an anonymous type is named as such") {
            val logger = RecordingLogger()
            val writer = writerOf(logger)
            val anonymous = object : RuntimeException() {}

            writer.write(logger, LogLevel.Warn) {
                failure(anonymous, writer.settings)
                MESSAGE
            }

            logger.single(MESSAGE).text(TYPE_KEY) shouldBe "<anonymous>"
        }
    }

    context("a peer") {
        test("is shown by its user and its process, and what could not be read as null") {
            val logger = RecordingLogger()
            val writer = writerOf(logger)

            listOf(IpcPeer(ALICE, ALICE_PROCESS), IpcPeer.UNKNOWN).forEach { peer ->
                writer.write(logger, LogLevel.Info) {
                    peer(peer)
                    MESSAGE
                }
            }

            val (known, unknown) = logger.of(MESSAGE)
            known.text(USER_KEY) shouldBe "alice"
            known.number(PROCESS_KEY) shouldBe ALICE_PROCESS
            unknown.fields[USER_KEY] shouldBe LogValue.Null
            unknown.fields[PROCESS_KEY] shouldBe LogValue.Null
        }
    }

    context("long text") {
        test("is cut to the longest logged text and marked as cut") {
            val exact = "b".repeat(Limits.MAX_LOGGED_TEXT_LENGTH)
            val long = "a".repeat(Limits.MAX_LOGGED_TEXT_LENGTH + 1)

            bounded(exact) shouldBe exact
            bounded(long) shouldBe "a".repeat(Limits.MAX_LOGGED_TEXT_LENGTH - CUT.length) + CUT
            bounded(long).length shouldBe Limits.MAX_LOGGED_TEXT_LENGTH
        }

        test("never splits a surrogate pair") {
            val kept = Limits.MAX_LOGGED_TEXT_LENGTH - CUT.length
            val text = "a".repeat(kept - 1) + "😀" + "a".repeat(kept)

            bounded(text) shouldBe "a".repeat(kept - 1) + CUT
        }
    }
})
