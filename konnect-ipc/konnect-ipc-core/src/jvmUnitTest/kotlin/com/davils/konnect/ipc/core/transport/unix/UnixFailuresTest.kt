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

package com.davils.konnect.ipc.core.transport.unix

import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val ACCESS_DENIED: Long = 13L
private const val MESSAGE: String = "the call failed"

class UnixFailuresTest : FunSpec({
    context("the failures of the unix bindings") {
        test("keep their constant message") {
            AddressInUseException(MESSAGE).message shouldBe MESSAGE
            ConnectionRefusedException(MESSAGE).message shouldBe MESSAGE
            SocketClosedException(MESSAGE).message shouldBe MESSAGE
        }

        test("keep the error number of a failed system call") {
            val failure = SystemCallException(code = ACCESS_DENIED, message = MESSAGE)

            failure.code shouldBe ACCESS_DENIED
            failure.message shouldBe MESSAGE
        }
    }
})
