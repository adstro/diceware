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

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * For many seeded settings and dice, every Passphrase follows from its dice by the documented rules alone
 * (GLOSSARY, ADR 0002): one Roll per Word resolved against the Selected Word List, joined by the Separator,
 * then a digit and a symbol each from a two-dice Roll, and the same dice entered in Dice Mode give the same
 * Passphrase.
 */
class PassphrasePropertyTest {
    /** A seeded byte source that records every byte, so the test can work out what the dice should make. */
    private class RecordingRandom(seed: Int) : RandomBytes {
        private val random = Random(seed)
        val bytes = mutableListOf<Int>()

        override fun fill(bytes: ByteArray) {
            random.nextBytes(bytes)
            bytes.forEach { this.bytes += it.toInt() and 0xFF }
        }
    }

    @Test
    fun everyPassphraseIsTheWordsItsRollsResolveToJoinedAndFollowedByItsDigitAndSymbol() = runTest {
        val crashes = mutableListOf<Throwable>()
        val scope = CoroutineScope(
            backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job) +
                CoroutineExceptionHandler { _, e -> crashes += e },
        )
        val random = RecordingRandom(SEED)
        val generator = generator(random, scope = scope, wordLists = effShaped)
        generator.ready()
        val choose = Random(SEED)

        repeat(CASES) { case ->
            val options = PassphraseOptions(
                wordCount = choose.nextInt(1, 21),
                separator = Separator.entries.random(choose),
                capitalize = choose.nextBoolean(),
                appendDigit = choose.nextBoolean(),
                appendSymbol = choose.nextBoolean(),
                wordList = listOf(EffWordList.LARGE, EffWordList.SHORT_1).random(choose),
            )
            generator.apply(options)
            random.bytes.clear()

            generator.regenerate()

            // A byte of 252 or more would favor some faces, so it is not a die (ADR 0002: rejection sampling).
            val faces = random.bytes.filter { it < 252 }.map { it % 6 + 1 }
            val expected = Expected(options, faces)
            val ready = generator.state.value as GeneratorState.Ready
            assertEquals(expected.passphrase, ready.passphrase, "case $case: $options")
            assertEquals(expected.words, ready.words, "case $case")
            assertEquals(expected.strengthBits, ready.strengthBits, 1e-9, "case $case")
            assertEquals(expected.strengthBits < 64, ready.isWeak, "case $case")
            assertEquals(ready.passphrase, ready.parts.joinToString("") { it.shown }, "case $case")
            assertEquals(expected.words + expected.appended.map { it.toString() }, ready.parts.map { it.spoken })

            generator.change(OptionChange.SetMode(Mode.DICE))
            faces.forEach(generator::enterDie)
            assertEquals(ready, generator.state.value, "case $case: the same dice entered by hand")
            assertEquals(DiceStep.DONE, generator.diceEntry.value.step)
            generator.change(OptionChange.SetMode(Mode.RANDOM))
        }
        testScheduler.runCurrent()
        assertEquals(emptyList(), crashes)
    }

    @Test
    fun strengthBelow64BitsIsWeakAndExactly64IsNot() {
        assertEquals(true, GeneratorState.Ready("a", 63.99, listOf("a")).isWeak)
        assertEquals(false, GeneratorState.Ready("a", 64.0, listOf("a")).isWeak)
    }

    private fun Generator.apply(options: PassphraseOptions) {
        change(OptionChange.SetWordList(options.wordList))
        change(OptionChange.SetWordCount(options.wordCount))
        change(OptionChange.SetSeparator(options.separator))
        change(OptionChange.SetCapitalize(options.capitalize))
        change(OptionChange.SetAppendDigit(options.appendDigit))
        change(OptionChange.SetAppendSymbol(options.appendSymbol))
        assertEquals(options, this.options.value)
    }

    /** What [faces] must make under [options], worked out from the rules, using every face exactly once. */
    private class Expected(options: PassphraseOptions, faces: List<Int>) {
        private val dice = faces.iterator()
        private val dicePerRoll = if (options.wordList == EffWordList.LARGE) 5 else 4
        private val prefix = if (options.wordList == EffWordList.LARGE) "large" else "short1_"

        // effShaped names each Word after its list and Roll, e.g. `large12345`.
        val words = List(options.wordCount) {
            val word = prefix + List(dicePerRoll) { dice.next() }.joinToString("")
            if (options.capitalize) word.first().uppercase() + word.drop(1) else word
        }
        val appended = buildString {
            if (options.appendDigit) append(digit())
            if (options.appendSymbol) append("!@#$%&*-_+=?"[twoDiceOutcome() / 3])
        }
        val passphrase = words.joinToString(options.separator.text) + appended

        // log₂ of how many equally likely Passphrases these settings allow; capitalizing adds none.
        val strengthBits = (
            options.wordCount * dicePerRoll * ln(6.0) +
                (if (options.appendDigit) ln(10.0) else 0.0) +
                (if (options.appendSymbol) ln(12.0) else 0.0)
            ) / ln(2.0)

        init {
            assertEquals(false, dice.hasNext(), "dice rolled but not used")
        }

        /** Outcomes 0–29 give digits 0–9 three each; 30–35 are rolled again. */
        private fun digit(): Int {
            while (true) {
                val outcome = twoDiceOutcome()
                if (outcome < 30) return outcome / 3
            }
        }

        /** The first die is the tens digit of a base-6 number, 0–35. */
        private fun twoDiceOutcome() = (dice.next() - 1) * 6 + (dice.next() - 1)
    }

    private companion object {
        const val SEED = 2026
        const val CASES = 300
    }
}
