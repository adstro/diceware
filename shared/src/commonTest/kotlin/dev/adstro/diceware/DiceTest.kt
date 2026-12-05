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
import kotlin.test.assertEquals

class DiceTest {
    @Test
    fun eachDieIsOneToSixAndBytesThatWouldBiasTheFaceAreRejected() {
        // 252..255 would give faces 1..4 a fifth chance out of 256, so they are re-drawn.
        val random = ScriptedRandom(0, 5, 251, 252, 253, 254, 255, 3)
        val dice = Dice(random)

        assertEquals(listOf(1, 6, 6, 4), List(4) { dice.roll() })
        assertEquals(0, random.remaining)
    }
}
