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

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiceModeTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private fun roll(vararg dice: Int) = dice.forEach(rule::tapDie)

    @Test
    fun enteredDiceBuildThePassphraseOneRollPerWordDigitAndSymbol() {
        launchApp().use { _ ->
            rule.passphrase()
            rule.tap(R.string.word_list_eff_short_1)
            rule.setWordCount(2)
            rule.tap(R.string.separator_hyphen)
            listOf(R.string.capitalize, R.string.append_digit, R.string.append_symbol).forEach(rule::tap)
            rule.tap(R.string.mode_dice)
            rule.awaitText(string(R.string.awaiting_dice))
            rule.onNodeWithTag(PASSPHRASE_TAG).assertDoesNotExist()

            rule.tap(R.string.enter_dice)
            rule.onNodeWithText(string(R.string.remove_last_die)).assertIsNotEnabled()
            // EFF Short #1: 4 dice per Roll. 1111 is "acid", 6666 is "zoom".
            rule.awaitText("Word 1 of 2: roll 4 dice")
            roll(1, 1, 1, 1)
            rule.awaitText("Acid")
            rule.awaitText("Word 2 of 2: roll 4 dice")
            // A mistyped die is taken back and entered again.
            roll(6, 6, 6, 5)
            rule.tap(R.string.remove_last_die)
            roll(6)
            rule.awaitText("Zoom")

            rule.awaitText(string(R.string.dice_step_digit))
            // 6 6 is one of the 6 two-dice outcomes that would favor some digits, so it is rolled again.
            roll(6, 6)
            rule.awaitText(string(R.string.reroll_digit))
            // Outcome (2−1)×6 + (1−1) = 6 is digit 6 ÷ 3 = 2.
            roll(2, 1)
            rule.awaitText(string(R.string.dice_step_symbol))
            // Outcome 35 is the twelfth symbol.
            roll(6, 6)
            rule.awaitText(string(R.string.dice_complete))
            rule.tap(R.string.dice_done)

            assertEquals("Acid-Zoom2?", rule.passphrase())
        }
    }
}
