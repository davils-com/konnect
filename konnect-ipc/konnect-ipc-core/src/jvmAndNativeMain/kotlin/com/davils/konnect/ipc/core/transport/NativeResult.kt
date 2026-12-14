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

package com.davils.konnect.ipc.core.transport

import com.davils.kore.core.annotation.DavilsInternal
import kotlin.jvm.JvmInline

/**
 * The outcome of one call into the operating system: a value that is not negative, or the error code the operating
 * system reported, encoded together in one `Long` the way the native library of the named pipes returns it.
 *
 * It mirrors `NativeResult` of Kore, which only the JVM offers so far; Konnect moves to that one once Kore offers it
 * on Kotlin/Native as well.
 *
 * @since 2.0.0
 */
@DavilsInternal
@JvmInline
public value class NativeResult private constructor(private val encoded: Long) {
    /**
     * Whether the call succeeded.
     *
     * @since 2.0.0
     */
    public val isSuccess: Boolean get() = encoded >= 0L

    /**
     * The error code of a failed call, or zero for a successful one.
     *
     * @since 2.0.0
     */
    public val errorCode: Long
        get() {
            if (isSuccess) return 0L
            return -encoded
        }

    /**
     * The value of a successful call.
     *
     * @throws IllegalStateException if the call failed.
     * @since 2.0.0
     */
    public val value: Long
        get() {
            check(isSuccess) { "A failed native result carries no value, only the operating system error $errorCode" }
            return encoded
        }

    /**
     * Shows the value or the error code.
     *
     * @return the result as text.
     * @since 2.0.0
     */
    override fun toString(): String {
        if (isSuccess) return "NativeResult(value=$encoded)"
        return "NativeResult(errorCode=${-encoded})"
    }

    /**
     * Creates results.
     *
     * @since 2.0.0
     */
    public companion object {
        /**
         * Reads a result in the encoding of the native library: a value that is not negative, or a negated error
         * code.
         *
         * @param encoded the encoded result.
         * @return the result.
         * @throws IllegalArgumentException if [encoded] is [Long.MIN_VALUE], which no error code negates to.
         * @since 2.0.0
         */
        public fun fromEncoded(encoded: Long): NativeResult {
            require(encoded != Long.MIN_VALUE) {
                "An encoded native result cannot be ${Long.MIN_VALUE}, because no error code above zero negates to it"
            }
            return NativeResult(encoded)
        }

        /**
         * Creates a successful result.
         *
         * @param value the value, not negative.
         * @return the result.
         * @throws IllegalArgumentException if [value] is negative.
         * @since 2.0.0
         */
        public fun success(value: Long): NativeResult {
            require(value >= 0L) { "A successful native result must not be negative, but was $value" }
            return NativeResult(value)
        }

        /**
         * Creates a failed result.
         *
         * @param code the error code of the operating system, above zero.
         * @return the result.
         * @throws IllegalArgumentException if [code] is not above zero.
         * @since 2.0.0
         */
        public fun failure(code: Long): NativeResult {
            require(code > 0L) { "An operating system error code must be above zero, but was $code" }
            return NativeResult(-code)
        }
    }
}
