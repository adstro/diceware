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

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.adstro.diceware.SharedFilesProvider.ANIMALS
import dev.adstro.diceware.SharedFilesProvider.FIVE_WORDS
import dev.adstro.diceware.SharedFilesProvider.uriOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WordListsTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val animalWords = (0 until 1296).map { "animal$it" }.toSet()
    private val smallListDetails = "1,296 Words · 10.3 bits per Word"

    private fun share(name: String) =
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uriOf(name))

    private fun open(name: String) = Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(name), "text/plain")

    private fun dismissImportResult(message: String) {
        rule.awaitText(message)
        rule.onNodeWithText(string(R.string.ok)).performClick()
    }

    @Test
    fun aSharedWordListIsImportedRenamedUsedAndDeletedFallingBackToEffLarge() {
        launchApp(share(ANIMALS)).use { _ ->
            dismissImportResult(string(R.string.import_done, "animals"))
            assertEquals(3, rule.onAllNodesWithText(smallListDetails).fetchSemanticsNodes().size)

            rule.onNodeWithContentDescription(string(R.string.word_list_actions, "animals")).performClick()
            rule.onNodeWithText(string(R.string.rename)).performClick()
            rule.onNode(hasSetTextAction()).performTextReplacement("Zoo")
            rule.onAllNodesWithText(string(R.string.rename)).onLast().performClick()
            rule.awaitText("Zoo")

            rule.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
            rule.onNodeWithText("Zoo").performScrollTo().performClick()
            assertTrue(animalWords.containsAll(rule.passphrase { it.startsWith("animal") }.split(" ")))

            rule.openFromOverflow(R.string.word_lists)
            rule.onNodeWithContentDescription(string(R.string.word_list_actions, "Zoo")).performClick()
            rule.onNodeWithText(string(R.string.delete)).performClick()
            rule.onNodeWithText(string(R.string.delete)).performClick()
            rule.waitUntil { rule.onAllNodesWithText("Zoo").fetchSemanticsNodes().isEmpty() }
            rule.pressBack()

            val words = rule.passphrase { !it.startsWith("animal") }.split(" ")
            assertTrue("$words not all in EFF Large", effLargeWords.containsAll(words))
            rule.onNodeWithText(string(R.string.word_list_eff_large)).assertIsSelected()
            rule.onNodeWithText("Zoo").assertDoesNotExist()
        }
    }

    @Test
    fun aFileOpenedWithTheAppIsImported() {
        launchApp(open(ANIMALS)).use { _ ->
            dismissImportResult(string(R.string.import_done, "animals"))
            rule.onNodeWithText("animals").assertIsDisplayed()
        }
    }

    @Test
    fun aFileThatIsNotAWordListShowsWhyAndImportsNothing() {
        launchApp(open(FIVE_WORDS)).use { _ ->
            dismissImportResult(app.resources.getQuantityString(R.plurals.import_wrong_word_count, 5, 5))

            assertEquals(2, rule.onAllNodesWithText(smallListDetails).fetchSemanticsNodes().size)
            rule.onNodeWithText("five").assertDoesNotExist()
        }
    }

    @Test
    fun aShareToTheRunningAppIsImportedThereAndBackReturnsToTheSamePassphrase() {
        // Not ActivityScenario: it tracks its activity by the launch intent, which the share replaces.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val running = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val before = rule.passphrase()

        running.startActivity(share(ANIMALS).setClass(app, MainActivity::class.java))

        dismissImportResult(string(R.string.import_done, "animals"))
        instrumentation.runOnMainSync {
            assertEquals(
                listOf(running),
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList(),
            )
        }
        rule.pressBack()
        assertEquals(before, rule.passphrase())
        running.finish()
    }
}
