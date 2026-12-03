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

import com.davils.kore.core.annotation.DavilsInternal
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val COUNT: Int = 9
private const val FOURTH: Long = 4L
private const val EIGHTH: Long = 8L

class OccurrencesTest : FunSpec({
    context("occurrences") {
        test("are reported at every power of two with their count") {
            val occurrences = Occurrences()

            val reported = List(COUNT) { occurrences.next() }

            reported shouldBe listOf(1L, 2L, 0L, FOURTH, 0L, 0L, 0L, EIGHTH, 0L)
        }

        test("start again from the first once reset") {
            val occurrences = Occurrences()
            repeat(COUNT) { occurrences.next() }

            occurrences.reset()

            occurrences.next() shouldBe 1L
        }
    }
})
