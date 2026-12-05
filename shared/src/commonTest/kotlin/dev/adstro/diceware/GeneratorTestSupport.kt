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

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.assertEquals

/** A Diceware-format 6⁴ Word List where each Word spells its own Roll, e.g. `1234\tw1234`. */
internal val rollNamedList: WordList = WordList.parse(
    allRolls(4).joinToString("\n") { "$it\tw$it" },
)

/** Imports a Diceware-format Custom Word List whose Words name their Roll, e.g. `custom11111`. */
internal suspend fun Generator.importCustom(dice: Int, prefix: String): CustomWordListId {
    val text = allRolls(dice).joinToString("\n") { "$it\t$prefix$it" }
    library.import("$prefix.txt", text.length.toLong()) { Buffer().writeUtf8(text) }
    assertEquals(ImportState.Imported(prefix), library.importState.value)
    return library.wordLists.value.last().id as CustomWordListId
}

/** Shaped like the EFF Word Lists (Large 6⁵, Shorts 6⁴); each Word names its list and Roll. */
internal val effShaped: Map<EffWordList, WordList> = mapOf(
    EffWordList.LARGE to rollNamed(5, "large"),
    EffWordList.SHORT_1 to rollNamed(4, "short1_"),
    EffWordList.SHORT_2 to rollNamed(4, "short2_"),
)

internal fun rollNamed(dice: Int, prefix: String): WordList =
    WordList.parse(allRolls(dice).joinToString("\n") { "$it\t$prefix$it" })

internal fun ones(dice: Int): IntArray = diceBytes(*IntArray(dice) { 1 })

internal fun TestScope.generator(
    random: RandomBytes,
    fileSystem: FileSystem = FakeFileSystem(),
    scope: CoroutineScope = backgroundScope,
    wordLists: Map<EffWordList, WordList> = EffWordList.entries.associateWith { rollNamedList },
) = Generator(
    WordListLibrary({ wordLists }, fileSystem, "/lists".toPath(), scope, StandardTestDispatcher(testScheduler)),
    random,
    settingsIn(fileSystem, scope),
    scope,
)

/** DataStore Preferences over an in-memory file system, so "sessions" can share it. */
internal fun settingsIn(fileSystem: FileSystem, scope: CoroutineScope): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        storage = OkioStorage(fileSystem, PreferencesSerializer) { "/settings.preferences_pb".toPath() },
        scope = scope,
    )

internal suspend fun Generator.settled(): GeneratorState = state.first { it != GeneratorState.Loading }

internal suspend fun Generator.ready(): GeneratorState.Ready = state.filterIsInstance<GeneratorState.Ready>().first()

internal fun allRolls(dice: Int): List<String> =
    if (dice == 0) listOf("") else allRolls(dice - 1).flatMap { prefix -> (1..6).map { prefix + it } }
