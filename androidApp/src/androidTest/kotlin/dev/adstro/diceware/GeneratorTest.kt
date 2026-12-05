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

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratorTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var scenario: AutoCloseable

    @Before
    fun launch() {
        scenario = launchApp()
    }

    @After
    fun close() = scenario.close()

    private fun assertWordsFrom(words: Set<String>, passphrase: String, separator: String = " ") {
        val shown = passphrase.split(separator)
        assertEquals(passphrase, 6, shown.size)
        assertTrue("$shown not all from the Word List", words.containsAll(shown))
    }

    @Test
    fun opensWithASixWordEffLargePassphraseAndItsStrength() {
        assertWordsFrom(effLargeWords, rule.passphrase())
        // 6 Words × 5 dice × log₂6.
        rule.onNodeWithText("Strength: 77.5 bits").assertExists()
        rule.onNodeWithText(string(R.string.weak_warning)).assertDoesNotExist()
    }

    @Test
    fun rollingAgainShowsAFreshPassphrase() {
        val first = rule.passphrase()

        rule.tap(R.string.regenerate)

        // Same 6 Words twice in a row: 1 in 7776⁶ (~2⁻⁷⁷).
        assertNotEquals(first, rule.passphrase { it != first })
    }

    @Test
    fun eachWordListRollsFromItsOwnWords() {
        rule.passphrase()

        mapOf(
            R.string.word_list_eff_short_1 to EffWordList.SHORT_1,
            R.string.word_list_eff_short_2 to EffWordList.SHORT_2,
            R.string.word_list_eff_large to EffWordList.LARGE,
        ).forEach { (label, wordList) ->
            rule.tap(label)
            val words = effWords(wordList.fileName)
            assertWordsFrom(words, rule.passphrase { it.split(" ").all(words::contains) })
        }
        rule.awaitText("Strength: 77.5 bits")
    }

    @Test
    fun aShortWordListRollsFourDicePerWord() {
        rule.passphrase()

        rule.tap(R.string.word_list_eff_short_1)

        // 6 Words × 4 dice × log₂6.
        rule.awaitText("Strength: 62.0 bits")
    }

    @Test
    fun theWordCountSliderSetsHowManyWordsAndFewWordsWarn() {
        rule.passphrase()

        rule.setWordCount(4)
        assertEquals(4, rule.passphrase { it.split(" ").size == 4 }.split(" ").size)
        rule.awaitText("Strength: 51.7 bits")
        rule.onNodeWithText(string(R.string.weak_warning)).assertExists()

        rule.setWordCount(20)
        assertEquals(20, rule.passphrase { it.split(" ").size == 20 }.split(" ").size)
        rule.onNodeWithText(string(R.string.weak_warning)).assertDoesNotExist()
    }

    @Test
    fun eachSeparatorGoesBetweenTheWords() {
        rule.passphrase()

        mapOf(
            R.string.separator_hyphen to "-",
            R.string.separator_period to ".",
            R.string.separator_underscore to "_",
            R.string.separator_space to " ",
        ).forEach { (label, separator) ->
            rule.tap(label)
            assertWordsFrom(effLargeWords, rule.passphrase { it.split(separator).size == 6 }, separator)
        }

        rule.tap(R.string.separator_none)
        val joined = rule.passphrase { ' ' !in it }
        assertTrue(joined, isWordsJoined(joined, 6))
    }

    /** Whether [text] is exactly [count] EFF Large Words with nothing between them. */
    private fun isWordsJoined(text: String, count: Int): Boolean = if (count == 0) {
        text.isEmpty()
    } else {
        (1..text.length).any { text.take(it) in effLargeWords && isWordsJoined(text.drop(it), count - 1) }
    }

    @Test
    fun capitalizeDigitAndSymbolShapeThePassphraseAndTurnOff() {
        rule.passphrase()
        val toggles = listOf(R.string.capitalize, R.string.append_digit, R.string.append_symbol)
        val shaped = Regex("([A-Z][a-z-]* ){5}[A-Z][a-z-]*[0-9][!@#$%&*\\-_+=?]")

        toggles.forEach { rule.tap(it) }
        toggles.forEach { rule.onNodeWithText(string(it)).assertIsOn() }
        assertTrue(shaped.matches(rule.passphrase(shaped::matches)))
        // 77.5 + log₂10 + log₂12.
        rule.awaitText("Strength: 84.5 bits")

        toggles.forEach { rule.tap(it) }
        toggles.forEach { rule.onNodeWithText(string(it)).assertIsOff() }
        assertWordsFrom(effLargeWords, rule.passphrase { it.split(" ").all(effLargeWords::contains) })
    }

    @Test
    fun copyPutsThePassphraseOnTheClipboardMarkedSensitive() {
        val shown = rule.passphrase()

        rule.tap(R.string.copy)
        rule.waitForIdle()

        val clip = checkNotNull(app.getSystemService(ClipboardManager::class.java).primaryClip)
        assertEquals(shown, clip.getItemAt(0).text.toString())
        assertTrue(checkNotNull(clip.description.extras).getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }
}
