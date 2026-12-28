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

package com.davils.konnect.ipc.core.transport

import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private const val RESOURCE: String = "socket"

class HandoverTest : FunSpec({
    context("a resource") {
        test("that reaches its caller is not released") {
            val released = mutableListOf<String>()
            val handover = Handover(released::add)

            handover.deliver { handover.offer(RESOURCE) } shouldBe RESOURCE

            released shouldBe emptyList()
        }

        test("that was offered but not returned is released once") {
            val released = mutableListOf<String>()
            val handover = Handover(released::add)

            val delivered = handover.deliver {
                handover.offer(RESOURCE)
                null
            }

            delivered.shouldBeNull()
            released shouldBe listOf(RESOURCE)
        }

        test("that was offered before a failure is released and the failure is thrown") {
            val released = mutableListOf<String>()
            val handover = Handover(released::add)

            shouldThrow<IllegalStateException> {
                handover.deliver<String> {
                    handover.offer(RESOURCE)
                    error("gave up")
                }
            }

            released shouldBe listOf(RESOURCE)
        }

        test("that was never opened is not released") {
            val released = mutableListOf<String>()
            val handover = Handover(released::add)

            handover.deliver { null }.shouldBeNull()

            released shouldBe emptyList()
        }
    }
})
