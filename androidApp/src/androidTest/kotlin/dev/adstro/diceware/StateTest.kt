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

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StateTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val toggles = listOf(R.string.capitalize, R.string.append_digit, R.string.append_symbol)

    /** EFF Short #1, 4 Words, Period, every toggle on: a Passphrase like "Acid.Acorn.Acre.Zoom7?". */
    private val shaped = Regex("([A-Z][a-z]*\\.){3}[A-Z][a-z]*[0-9][!@#$%&*\\-_+=?]")

    private fun chooseEveryNonDefaultOption() {
        rule.passphrase()
        rule.tap(R.string.word_list_eff_short_1)
        rule.setWordCount(4)
        rule.tap(R.string.separator_period)
        toggles.forEach(rule::tap)
        rule.passphrase(shaped::matches)
    }

    private fun assertEveryNonDefaultOptionShown() {
        assertTrue(shaped.matches(rule.passphrase()))
        rule.onNodeWithText(string(R.string.word_list_eff_short_1)).performScrollTo().assertIsSelected()
        rule.onNodeWithText(string(R.string.word_count, 4)).assertExists()
        rule.onNodeWithText(string(R.string.separator_period)).performScrollTo().assertIsSelected()
        toggles.forEach { rule.onNodeWithText(string(it)).performScrollTo().assertIsOn() }
    }

    @Test
    fun everyOptionIsKeptWhenTheAppIsClosedAndOpenedAgain() {
        launchApp().use { chooseEveryNonDefaultOption() }

        launchApp().use { assertEveryNonDefaultOptionShown() }
    }

    @Test
    fun rotatingKeepsThePassphraseAndOptions() {
        launchApp().use { scenario ->
            chooseEveryNonDefaultOption()
            val before = rule.passphrase()

            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            rule.waitUntil { scenario.isIn(Configuration.ORIENTATION_LANDSCAPE) }

            assertEquals(before, rule.passphrase())
            assertEveryNonDefaultOptionShown()
        }
    }

    @Test
    fun theOpenScreenAndThePassphraseBehindItAreRestoredWhenTheActivityIsRecreated() {
        launchApp().use { scenario ->
            val before = rule.passphrase()
            rule.openFromOverflow(R.string.word_lists)
            rule.awaitText(string(R.string.eff_check_for_updates))

            scenario.recreate()

            rule.awaitText(string(R.string.eff_check_for_updates))
            rule.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
            assertEquals(before, rule.passphrase())
        }
    }

    @Test
    fun aboutExplainsDicewareAndUpReturnsToTheSamePassphrase() {
        launchApp().use { _ ->
            val before = rule.passphrase()

            rule.openFromOverflow(R.string.about)
            listOf(R.string.about_diceware_body, R.string.about_word_lists_body, R.string.about_privacy_body).forEach {
                rule.onNodeWithText(string(it)).performScrollTo().assertExists()
            }
            rule.pressBack()

            assertEquals(before, rule.passphrase())
        }
    }

    private fun ActivityScenario<MainActivity>.isIn(orientation: Int): Boolean {
        var current = 0
        onActivity { current = it.resources.configuration.orientation }
        return current == orientation
    }
}
