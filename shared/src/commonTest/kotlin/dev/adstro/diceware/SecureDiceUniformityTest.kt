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

import kotlin.test.Test
import kotlin.test.assertTrue

/** Runs against the real platform generator (SecureRandom on JVM/Android, SecRandomCopyBytes on iOS). */
class SecureDiceUniformityTest {
    @Test
    fun dieFacesFromTheSecureGeneratorAreUniform() {
        val rolls = 60_000
        val dice = Dice(secureRandomBytes())
        val counts = IntArray(6)
        repeat(rolls) { counts[dice.roll() - 1]++ }

        val expected = rolls / 6.0
        val chiSquare = counts.sumOf { (it - expected) * (it - expected) / expected }
        // Critical value for 5 degrees of freedom at p = 0.0001: a fair die fails 1 run in 10,000.
        assertTrue(chiSquare < 25.745, "Die faces not uniform: counts=${counts.toList()}, chi²=$chiSquare")
    }
}
