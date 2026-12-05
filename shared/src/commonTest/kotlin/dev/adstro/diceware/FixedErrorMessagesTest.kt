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
