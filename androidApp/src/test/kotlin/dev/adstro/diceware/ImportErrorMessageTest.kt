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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A rejected file, or a rejected EFF update, tells the user why, naming the offending line. */
@RunWith(AndroidJUnit4::class)
class ImportErrorMessageTest {
    @get:Rule
    val rule = createComposeRule()

    private var importState by mutableStateOf<ImportState>(ImportState.Idle)
    private var effUpdateState by mutableStateOf<EffUpdateState>(EffUpdateState.Idle)

    private fun assertShown(message: String) = rule.onNodeWithText(message).assertIsDisplayed()

    @Test
    fun eachImportErrorIsExplained() {
        rule.setContent { DicewareTheme { WordListsScreen(emptyList(), importState, effUpdateState, onAction = {}) } }

        mapOf(
            ImportError.WrongWordCount(1) to "Not imported: the file has 1 Word, but a Word List needs exactly 6ⁿ " +
                "Words (1,296, 7,776, 46,656, …).",
            ImportError.DuplicateWord(1200, "Zoom", 3) to
                "Not imported: line 1,200, “Zoom”, repeats the Word on line 3 (ignoring case).",
            ImportError.BadLine(2, LineProblem.WORD_HAS_WHITESPACE) to
                "Not imported, line 2: the Word contains a space.",
            ImportError.BadLine(3, LineProblem.INVALID_ROLL) to "Not imported, line 3: the Roll must be digits 1 to 6.",
            ImportError.BadLine(4, LineProblem.MIXED_ROLL_LENGTH) to
                "Not imported, line 4: the Roll has a different number of dice from line 1.",
            ImportError.BadLine(5, LineProblem.MISSING_ROLL) to "Not imported, line 5: there is no Roll.",
            ImportError.BadLine(6, LineProblem.LINE_TOO_LONG) to "Not imported: line 6 is too long to be a Word.",
            ImportError.BadLine(7, LineProblem.NOT_TEXT) to "Not imported: line 7 is not UTF-8 text.",
            ImportError.RollNotFound("1234") to "Not imported: no line has the Roll 1234.",
            ImportError.RepeatedRoll(9, 8) to "Not imported, line 9: the Roll repeats the Roll on line 8.",
            ImportError.AlreadyImported("Animals") to "Not imported: already imported as Animals.",
            ImportError.AlreadyImportedAsEff(EffWordList.SHORT_2) to "Not imported: already imported as EFF Short #2.",
            ImportError.Unreadable to "Not imported: the file could not be read.",
            ImportError.StorageFailed to "Not imported: there is not enough storage space. Nothing was saved.",
        ).forEach { (error, message) ->
            importState = ImportState.Failed(error)
            assertShown(message)
        }
    }

    @Test
    fun anInvalidEffUpdateNamesTheListAndWhy() {
        rule.setContent { DicewareTheme { WordListsScreen(emptyList(), importState, effUpdateState, onAction = {}) } }

        val invalid = EffUpdateError.Invalid(EffWordList.LARGE, ImportError.WrongWordCount(7775))
        effUpdateState = EffUpdateState.Failed(invalid)

        assertShown(
            "EFF Large from eff.org is not a valid Word List. Not imported: the file has 7,775 Words, but a Word " +
                "List needs exactly 6ⁿ Words (1,296, 7,776, 46,656, …). Nothing was changed.",
        )
    }
}
