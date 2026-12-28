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

import com.davils.konnect.ipc.server.http.exchange.Rejection
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.Headers
import io.ktor.http.HttpMethod

private const val LIMIT: Long = 10
private const val LENGTH: String = "Content-Length"
private const val FOUR: Long = 4
private const val HOST: String = "Host"
private const val HTTP_1_0: String = "HTTP/1.0"

private fun headOf(vararg headers: Pair<String, String>, version: String = "HTTP/1.1"): RequestHead =
    bareHead(HOST to "konnect", *headers, version = version)

private fun bareHead(vararg headers: Pair<String, String>, version: String = "HTTP/1.1"): RequestHead {
    val built = Headers.build { headers.forEach { [name, value] -> append(name, value) } }
    return RequestHead(method = HttpMethod.Post, uri = "/", version = version, headers = built)
}

private fun framingOf(vararg headers: Pair<String, String>): Admission = RequestAdmission.of(headOf(*headers), LIMIT)

class RequestAdmissionTest : FunSpec({
    context("the length of a body") {
        test("frames nothing without a declaration and nothing for zero") {
            framingOf() shouldBe Admission.Admitted(headOf(), BodyFraming.Empty)
            val zero = LENGTH to "0"
            framingOf(zero) shouldBe Admission.Admitted(headOf(zero), BodyFraming.Empty)
        }

        test("frames the declared bytes when every declaration agrees") {
            val first = LENGTH to "4"

            framingOf(first, first) shouldBe Admission.Admitted(headOf(first, first), BodyFraming.Length(FOUR))
        }

        test("refuses declarations that disagree, carry a sign, are no number or exceed the limit") {
            framingOf(LENGTH to "4", LENGTH to "5") shouldBe Admission.Rejected(Rejection.Malformed)
            framingOf(LENGTH to "-4") shouldBe Admission.Rejected(Rejection.Malformed)
            framingOf(LENGTH to "+4") shouldBe Admission.Rejected(Rejection.Malformed)
            framingOf(LENGTH to "") shouldBe Admission.Rejected(Rejection.Malformed)
            framingOf(LENGTH to "99999999999999999999") shouldBe Admission.Rejected(Rejection.Malformed)
            framingOf(LENGTH to "11") shouldBe Admission.Rejected(Rejection.BodyTooLarge)
        }
    }

    context("an encoding") {
        test("of chunks in any case frames chunks") {
            val chunked = "Transfer-Encoding" to "Chunked"

            framingOf(chunked) shouldBe Admission.Admitted(headOf(chunked), BodyFraming.Chunked)
        }

        test("declared twice is refused") {
            val chunked = "Transfer-Encoding" to "chunked"

            framingOf(chunked, chunked) shouldBe Admission.Rejected(Rejection.Encoding)
        }
    }

    context("a host") {
        test("is needed exactly once by HTTP/1.1 and at most once by HTTP/1.0") {
            val named = HOST to "konnect"
            val refused = Admission.Rejected(Rejection.Malformed)

            RequestAdmission.of(bareHead(named), LIMIT).shouldBeInstanceOf<Admission.Admitted>()
            RequestAdmission.of(bareHead(HOST to ""), LIMIT).shouldBeInstanceOf<Admission.Admitted>()
            RequestAdmission.of(bareHead(), LIMIT) shouldBe refused
            RequestAdmission.of(bareHead(named, named), LIMIT) shouldBe refused
            RequestAdmission.of(bareHead(version = HTTP_1_0), LIMIT).shouldBeInstanceOf<Admission.Admitted>()
            RequestAdmission.of(bareHead(named, named, version = HTTP_1_0), LIMIT) shouldBe refused
        }

        test("that is not a host with an optional port is refused") {
            framingOf().shouldBeInstanceOf<Admission.Admitted>()
            RequestAdmission.of(bareHead(HOST to "a/b"), LIMIT) shouldBe Admission.Rejected(Rejection.Malformed)
            RequestAdmission.of(bareHead(HOST to "a:70000"), LIMIT) shouldBe Admission.Rejected(Rejection.Malformed)
        }
    }

    context("an expectation") {
        test("of 100-continue in any case is admitted") {
            val expect = "Expect" to "100-Continue"

            framingOf(expect) shouldBe Admission.Admitted(headOf(expect), BodyFraming.Empty)
        }
    }

    context("a request") {
        test("is kept alive by HTTP/1.1 unless it asks to close and by HTTP/1.0 only when it asks to") {
            headOf().isPersistent shouldBe true
            headOf("Connection" to "Upgrade, Close").isPersistent shouldBe false
            headOf(version = HTTP_1_0).isPersistent shouldBe false
            headOf("Connection" to "Keep-Alive", version = HTTP_1_0).isPersistent shouldBe true
        }

        test("expects to continue only when it says so") {
            headOf().isContinueExpected shouldBe false
            headOf("Expect" to "100-continue").isContinueExpected shouldBe true
            headOf().isHead shouldBe false
        }
    }
})
