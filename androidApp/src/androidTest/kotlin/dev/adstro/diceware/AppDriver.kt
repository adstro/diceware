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

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry

private const val TIMEOUT_MS = 10_000L

val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

fun string(@StringRes id: Int, vararg args: Any): String = app.getString(id, *args)

fun launchApp(intent: Intent = Intent(Intent.ACTION_MAIN)): ActivityScenario<MainActivity> =
    ActivityScenario.launch(intent.setClass(app, MainActivity::class.java))

/** Every Word of the bundled EFF Word List in [fileName]. */
fun effWords(fileName: String): Set<String> =
    app.assets.open(fileName).bufferedReader().readLines().map { it.substringAfter('\t') }.toSet()

val effLargeWords by lazy { effWords(EffWordList.LARGE.fileName) }

/** The Passphrase on screen once it meets [condition]; the core rolls off the main thread, so wait for it. */
fun ComposeTestRule.passphrase(condition: (String) -> Boolean = { true }): String {
    fun shown() = onAllNodesWithTag(PASSPHRASE_TAG).fetchSemanticsNodes().firstOrNull()?.config?.get(PassphraseText)
    waitUntil(TIMEOUT_MS) { shown()?.let(condition) == true }
    return checkNotNull(shown())
}

fun ComposeTestRule.awaitText(text: String, substring: Boolean = false) =
    waitUntil(TIMEOUT_MS) { onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }

fun ComposeTestRule.tap(@StringRes id: Int) {
    onNodeWithText(string(id)).performScrollTo().performClick()
}

fun ComposeTestRule.tapDie(face: Int) {
    onNodeWithContentDescription(string(R.string.die_face, face)).performScrollTo().performClick()
}

fun ComposeTestRule.setWordCount(count: Int) {
    onNodeWithTag(WORD_COUNT_TAG).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
        it(count.toFloat())
    }
}

fun ComposeTestRule.openFromOverflow(@StringRes item: Int) {
    onNodeWithContentDescription(string(R.string.more_options)).performClick()
    onNodeWithText(string(item)).performClick()
}

/** The system back key, as the user presses it. */
fun ComposeTestRule.pressBack() {
    waitForIdle()
    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
}
