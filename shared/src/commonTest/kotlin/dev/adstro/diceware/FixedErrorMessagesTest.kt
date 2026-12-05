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
import kotlin.test.assertFailsWith

/** Crash reports upload exception messages verbatim, so none may depend on the input (ADR 0003). */
class FixedErrorMessagesTest {
    @Test
    fun aWordListOfTheWrongSizeFailsWithTheSameMessageWhateverItsSize() {
        val oneDie = assertFailsWith<IllegalArgumentException> { WordList.parse("1\ta\n2\tb") }
        val twoDice = assertFailsWith<IllegalArgumentException> { WordList.parse("11\ta") }

        assertEquals(oneDie.message, twoDice.message)
    }

    @Test
    fun aRollOfTheWrongSizeFailsWithTheSameMessageWhateverTheWordList() {
        val oneDie = WordList.parse((1..6).joinToString("\n") { "$it\tw$it" })
        val twoDice = WordList.parse((11..66).filter { it % 10 in 1..6 }.joinToString("\n") { "$it\tw$it" })

        assertEquals(
            assertFailsWith<IllegalArgumentException> { oneDie.resolve(listOf(1, 1, 1)) }.message,
            assertFailsWith<IllegalArgumentException> { twoDice.resolve(listOf(1, 1, 1)) }.message,
        )
    }
}
