/*
 * Copyright 2026 Adam Stroud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.adstro.diceware

/** A source of cryptographically secure random bytes. Throws [RandomnessUnavailableException] rather than fall back. */
fun interface RandomBytes {
    fun fill(bytes: ByteArray)
}

class RandomnessUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The operating system's secure random generator. */
expect fun secureRandomBytes(): RandomBytes

/** The faces of a die are 1 to this. */
const val DIE_FACES = 6

/** The largest multiple of [DIE_FACES] a byte can hold (42 × 6), so taking bytes below it modulo 6 favors no face. */
private const val FAIR_BYTE_LIMIT = 252

/** Rolls one six-sided die at a time from [random]. */
class Dice(private val random: RandomBytes) {
    private val byte = ByteArray(1)

    fun roll(): Int {
        while (true) {
            random.fill(byte)
            val value = byte[0].toInt() and 0xFF
            if (value < FAIR_BYTE_LIMIT) return value % DIE_FACES + 1
        }
    }
}
