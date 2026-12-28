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

package com.davils.konnect.ipc.server.http.exchange.request

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private const val PORT: Int = 8080

class HostHeaderTest : FunSpec({
    context("a host") {
        test("is a name, an address or nothing, with or without a port") {
            HostHeader.parseOrNull("konnect.local:8080") shouldBe HostHeader(host = "konnect.local", port = PORT)
            HostHeader.parseOrNull("a-b_c~d!$&'()*+,;=%2F") shouldBe
                HostHeader(host = "a-b_c~d!$&'()*+,;=%2F", port = null)
            HostHeader.parseOrNull("[::1]:8080") shouldBe HostHeader(host = "[::1]", port = PORT)
            HostHeader.parseOrNull("[::ffff:127.0.0.1]") shouldBe HostHeader(host = "[::ffff:127.0.0.1]", port = null)
            HostHeader.parseOrNull("127.0.0.1:0") shouldBe HostHeader(host = "127.0.0.1", port = 0)
            HostHeader.parseOrNull("konnect:") shouldBe HostHeader(host = "konnect", port = null)
            HostHeader.parseOrNull("") shouldBe HostHeader(host = "", port = null)
        }

        test("is refused when it is anything else") {
            val refused = listOf(
                "a b", "a/b", "a@b", "a?b", "a#b", "a\\b", "a\"b", "ä", "a%2", "a%zz", "a%",
                "[::1", "::1]", "[]", "[::1]x", "[fe80::1%25eth0]", "[g::1]", "::1",
                "a:65536", "a:-1", "a:+1", "a:1x", "a:1:2", "a:99999999999", "a:٣",
            )

            refused.forEach { text -> HostHeader.parseOrNull(text).shouldBeNull() }
        }
    }
})
