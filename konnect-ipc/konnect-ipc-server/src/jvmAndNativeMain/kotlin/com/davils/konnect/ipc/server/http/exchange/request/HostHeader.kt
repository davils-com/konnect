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

private const val PORT: Char = ':'
private const val ADDRESS_START: Char = '['
private const val ADDRESS_END: Char = ']'
private const val ESCAPE: Char = '%'
private const val ESCAPE_LENGTH: Int = 2
private const val HIGHEST_PORT: Int = 65_535
private const val NAME_PUNCTUATION: String = "-._~!$&'()*+,;="
private const val ADDRESS_PUNCTUATION: String = ":."

internal data class HostHeader(val host: String, val port: Int?) {
    companion object {
        fun parseOrNull(text: String): HostHeader? {
            val host = hostIn(text)
            val port = text.removePrefix(host)
            val isValid = isHost(host) && isPort(port)
            return HostHeader(host, port.drop(1).toIntOrNull()).takeIf { isValid }
        }

        private fun hostIn(text: String): String {
            if (!text.startsWith(ADDRESS_START)) return text.substringBefore(PORT)
            return text.substring(startIndex = 0, endIndex = text.indexOf(ADDRESS_END) + 1)
        }

        private fun isHost(host: String): Boolean {
            if (!host.startsWith(ADDRESS_START)) return isName(host)
            val address = host.drop(1).dropLast(1)
            return address.isNotEmpty() && address.all(::isAddressCharacter)
        }

        private fun isName(host: String): Boolean = host.withIndex().all { [index, character] ->
            val isEscaped = character == ESCAPE && isEscape(host, index)
            isEscaped || isNameCharacter(character)
        }

        private fun isAddressCharacter(character: Char): Boolean = isHex(character) || character in ADDRESS_PUNCTUATION

        private fun isNameCharacter(character: Char): Boolean =
            character in 'a'..'z' || character in 'A'..'Z' || isDigit(character) || character in NAME_PUNCTUATION

        private fun isEscape(host: String, start: Int): Boolean {
            val digits = host.drop(start + 1).take(ESCAPE_LENGTH)
            return digits.length == ESCAPE_LENGTH && digits.all(::isHex)
        }

        private fun isPort(text: String): Boolean {
            if (text.isEmpty() || text == PORT.toString()) return true
            val digits = text.drop(1)
            val isNumber = text.startsWith(PORT) && digits.all(::isDigit)
            return isNumber && digits.toIntOrNull() in 0..HIGHEST_PORT
        }

        private fun isHex(character: Char): Boolean =
            isDigit(character) || character in 'a'..'f' || character in 'A'..'F'

        private fun isDigit(character: Char): Boolean = character in '0'..'9'
    }
}
