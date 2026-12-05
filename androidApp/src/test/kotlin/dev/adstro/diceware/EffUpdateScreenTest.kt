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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EffUpdateScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val actions = mutableListOf<String>()
    private var state by mutableStateOf<EffUpdateState>(EffUpdateState.Idle)
    private var change by mutableStateOf<ChangeState>(ChangeState.Idle)
    private var lists by mutableStateOf(
        listOf(
            WordListInfo(EffWordList.LARGE, null, 7776, 12.92),
            WordListInfo(EffWordList.SHORT_1, null, 1296, 10.34),
            WordListInfo(EffWordList.SHORT_2, null, 1296, 10.34),
        ),
    )

    private fun show() = rule.setContent {
        DicewareTheme {
            WordListsScreen(
                lists,
                ImportState.Idle,
                state,
                onAction = { action ->
                    when (action) {
                        WordListsAction.CheckForUpdates -> actions += "check"
                        WordListsAction.ApplyUpdate -> actions += "apply"
                        WordListsAction.DismissUpdate -> actions += "dismiss"
                        WordListsAction.RestoreBundledWordLists -> actions += "restore"
                        else -> {}
                    }
                },
            )
            ChangeResult(change) { actions += "dismissChange" }
        }
    }

    @Test
    fun checkForUpdatesIsForwardedAndUpToDateIsShown() {
        show()
        rule.onNodeWithText("Restore bundled lists").performScrollTo().assertIsNotEnabled()

        rule.onNodeWithText("Check for updates").performScrollTo().performClick()
        state = EffUpdateState.Checking
        rule.onNodeWithText("Checking eff.org…").assertExists()
        rule.onNodeWithText("Check for updates").assertIsNotEnabled()
        state = EffUpdateState.UpToDate
        rule.onNodeWithText("The EFF Word Lists are up to date.").assertExists()
        rule.onNodeWithText("OK").performClick()

        assertEquals(listOf("check", "dismiss"), actions)
    }

    @Test
    fun anUpdateShowsWhatChangedAndAppliesOnlyWhenConfirmed() {
        state = EffUpdateState.UpdateAvailable(
            listOf(
                EffWordListChange(
                    EffWordList.SHORT_1,
                    7,
                    2,
                    listOf("kiwi", "lime", "fig", "date", "plum"),
                    listOf("acid", "zoom"),
                ),
            ),
        )
        show()

        rule.onNodeWithText("EFF Short #1: 7 Words added, 2 removed").assertExists()
        rule.onNodeWithText("Added: kiwi, lime, fig, date, plum, …").assertExists()
        rule.onNodeWithText("Removed: acid, zoom").assertExists()
        rule.onNodeWithText("Update").performClick()

        assertEquals(listOf("apply"), actions)
    }

    @Test
    fun anUpdatedListIsMarkedAndCanBeRestored() {
        lists = lists.map { if (it.id == EffWordList.LARGE) it.copy(updated = true) else it }
        show()

        rule.onNodeWithText("7,776 Words · 12.9 bits per Word · Updated from eff.org").assertExists()
        rule.onNodeWithText("Restore bundled lists").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf("restore"), actions)
    }

    @Test
    fun aRenameOrDeleteThatCouldNotBeSavedSaysSoAndThatNothingChanged() {
        change = ChangeState.StorageFailed
        show()

        rule.onNodeWithText("There is not enough storage space to save the change. Nothing was changed.")
            .assertExists()
        rule.onNodeWithText("OK").performClick()

        assertEquals(listOf("dismissChange"), actions)
    }

    @Test
    fun aFailedCheckSaysWhyAndThatNothingChanged() {
        state = EffUpdateState.Failed(EffUpdateError.Redirected)
        show()

        rule.onNodeWithText(
            "eff.org redirected the download to another site, so it was refused. Nothing was changed.",
        ).assertExists()
    }
}
