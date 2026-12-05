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
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Generator keeps working through damaged files, full storage and input that comes too early. */
class GeneratorRecoveryTest {
    @Test
    fun aDamagedSettingsFileIsReplacedWithTheDefaults() = runTest {
        val directory = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "diceware-settings-${Random.nextLong().toULong()}"
        FileSystem.SYSTEM.createDirectories(directory)
        val settingsPath = directory / "settings.preferences_pb"
        FileSystem.SYSTEM.write(settingsPath) { writeUtf8("not a preferences file") }
        try {
            val generator = createGenerator(
                { allRolls(4).joinToString("\n") { roll -> "$roll\tw$roll" } },
                settingsPath.toString(),
                (directory / "lists").toString(),
                backgroundScope,
            )

            assertEquals(6, generator.ready().words.size)
            assertEquals(PassphraseOptions(), generator.options.value)
        } finally {
            FileSystem.SYSTEM.deleteRecursively(directory)
        }
    }

    @Test
    fun aSettingThatCanNotBeSavedStillApplies() = runTest {
        val fullDisk = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw IOException("No space left on device")
        }
        // On the app's main scope an uncaught failure crashes the app.
        val crashes = mutableListOf<Throwable>()
        val session = SupervisorJob()
        val scope = CoroutineScope(
            backgroundScope.coroutineContext + session + CoroutineExceptionHandler { _, e -> crashes += e },
        )
        val generator = Generator(
            WordListLibrary(
                { EffWordList.entries.associateWith { rollNamedList } },
                FakeFileSystem(),
                "/lists".toPath(),
                scope,
                StandardTestDispatcher(testScheduler),
            ),
            ScriptedRandom(*ones(24 + 12)),
            fullDisk,
            scope,
        )
        generator.ready()

        generator.change(OptionChange.SetWordCount(3))
        testScheduler.runCurrent()

        assertEquals(emptyList(), crashes)
        assertEquals("w1111 w1111 w1111", generator.ready().passphrase)
        assertEquals(3, generator.options.value.wordCount)
        session.cancel()
    }

    @Test
    fun aSelectedCustomWordListWithATruncatedFileFallsBackToEffLargeInTheNextSession() = runTest {
        val fileSystem = FakeFileSystem()
        fileSystem.allowDeletingOpenFiles = true
        fileSystem.allowReadsWhileWriting = true
        val firstSession = Job()
        val first = generator(
            ScriptedRandom(*ones(30 + 24)),
            fileSystem,
            CoroutineScope(coroutineContext + firstSession),
            effShaped,
        )
        first.ready()
        val id = first.importCustom(4, "custom")
        first.change(OptionChange.SetWordList(id))
        testScheduler.advanceUntilIdle()
        firstSession.cancelAndJoin()
        val offsets = "/lists".toPath() / "${id.sha256}.offsets"
        val half = fileSystem.read(offsets) { readByteString() }.let { it.substring(0, it.size / 2) }
        fileSystem.write(offsets) { write(half) }

        val second = generator(ScriptedRandom(*diceBytes(*IntArray(30) { 6 })), fileSystem, wordLists = effShaped)

        assertEquals(List(6) { "large66666" }.joinToString(" "), second.ready().passphrase)
        assertEquals(EffWordList.LARGE, second.options.value.wordList)
        assertEquals(3, second.library.wordLists.value.size)
    }

    @Test
    fun aSelectedCustomWordListThatCanNoLongerBeReadFallsBackToEffLarge() = runTest {
        val fileSystem = BreakableReads(FakeFileSystem())
        val generator = generator(ScriptedRandom(*ones(30 + 24 + 4 + 30 + 30)), fileSystem, wordLists = effShaped)
        generator.ready()
        val id = generator.importCustom(4, "custom")
        generator.change(OptionChange.SetWordList(id))
        fileSystem.broken = true

        generator.regenerate()
        testScheduler.runCurrent()

        assertEquals(List(6) { "large11111" }.joinToString(" "), generator.ready().passphrase)
        assertEquals(EffWordList.LARGE, generator.options.value.wordList)
        assertEquals(3, generator.library.wordLists.value.size)
    }

    @Test
    fun aSavedWordCountOutsideOneToTwentyIsClampedInTheNextSession() = runTest {
        for ((saved, clamped) in listOf(50 to 20, 0 to 1)) {
            val fileSystem = FakeFileSystem()
            val writing = Job()
            settingsIn(fileSystem, CoroutineScope(coroutineContext + writing)).edit {
                it[intPreferencesKey("word_count")] = saved
            }
            writing.cancelAndJoin()

            val session = Job()
            val generator =
                generator(ScriptedRandom(*ones(4 * clamped)), fileSystem, CoroutineScope(coroutineContext + session))

            // Each session's settings file must close, even on a failure, or the next test can't open its own.
            try {
                val passphrase = (generator.settled() as? GeneratorState.Ready)?.passphrase
                assertEquals(List(clamped) { "w1111" }.joinToString(" "), passphrase)
                assertEquals(clamped, generator.options.value.wordCount)
            } finally {
                session.cancelAndJoin()
            }
        }
    }

    @Test
    fun inputBeforeTheWordListsHaveLoadedIsIgnored() = runTest {
        val generator = generator(ScriptedRandom(*ones(24)))

        generator.enterDie(1)
        generator.regenerate()
        generator.change(OptionChange.SetWordCount(3))

        assertEquals(List(6) { "w1111" }.joinToString(" "), generator.ready().passphrase)
        assertEquals(PassphraseOptions(), generator.options.value)
    }
}
