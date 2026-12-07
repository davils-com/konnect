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

import com.davils.konnect.ipc.core.fixture.BrokenLogger
import com.davils.konnect.ipc.core.fixture.RecordingLogger
import com.davils.konnect.ipc.core.telemetry.ipcTelemetry
import com.davils.kore.core.validation.report.ValidationException
import com.davils.kore.core.validation.violation.ViolationCode
import com.davils.kore.kheck.Logger
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlin.coroutines.cancellation.CancellationException

private const val BROKEN: String = "broken"

private fun logging(logger: Logger, failures: FailureLogging = FailureLogging.Type): IpcLogging {
    val builder = IpcLoggingBuilder()
    builder.logger = logger
    builder.failures = failures
    return builder.build()
}

private fun openedBuilder(): IpcLoggingBuilder {
    var opened: IpcLoggingBuilder? = null
    ipcTelemetry { logging { opened = this } }
    return opened.shouldNotBeNull()
}

class IpcLoggingTest : FunSpec({
    context("the settings") {
        test("are safe by default") {
            IpcLogging.None.logger shouldBe Logger.None
            IpcLogging.None.failures shouldBe FailureLogging.Type
            IpcLoggingBuilder().build() shouldBe IpcLogging.None
            ipcTelemetry {}.logging shouldBe IpcLogging.None
        }

        test("compare by the logger and the setting of failures") {
            val logger = RecordingLogger()

            logging(logger) shouldBe logging(logger)
            logging(logger).hashCode() shouldBe logging(logger).hashCode()
            logging(logger) shouldNotBe logging(logger, FailureLogging.Full)
            logging(logger) shouldNotBe logging(Logger.None)
            logging(logger).equals(BROKEN) shouldBe false
        }

        test("show the name of the logger, or a placeholder when the logger cannot tell it") {
            logging(RecordingLogger()).toString() shouldBe "IpcLogging(logger=app, failures=Type)"
            val broken = BrokenLogger { CancellationException(BROKEN) }
            logging(broken, FailureLogging.Full).toString() shouldBe "IpcLogging(logger=?, failures=Full)"
        }
    }

    context("the block of the telemetry") {
        test("sets the logging of the telemetry") {
            val logger = RecordingLogger()

            val telemetry = ipcTelemetry {
                logging {
                    this.logger = logger
                    failures = FailureLogging.Full
                }
            }

            telemetry.logging.logger shouldBeSameInstanceAs logger
            telemetry.logging.failures shouldBe FailureLogging.Full
            telemetry.toString() shouldBe "IpcTelemetry(meters=false, events=false, traced=false, logged=true)"
        }

        test("is taken from the base unless it is declared again") {
            val logger = RecordingLogger()
            val base = ipcTelemetry { logging { this.logger = logger } }

            ipcTelemetry(base) {}.logging shouldBe base.logging
            ipcTelemetry(base) { logging {} }.logging shouldBe IpcLogging.None
        }

        test("is refused a second time") {
            val failure = shouldThrow<ValidationException> {
                ipcTelemetry {
                    logging {}
                    logging {}
                }
            }

            val violation = failure.report.violations.single()
            violation.code shouldBe ViolationCode.DUPLICATE
            violation.path.toString() shouldBe "logging"
        }

        test("refuses every change once built") {
            val builder = openedBuilder()

            shouldThrow<IllegalStateException> { builder.logger = Logger.None }
            shouldThrow<IllegalStateException> { builder.failures = FailureLogging.Full }
        }
    }
})
