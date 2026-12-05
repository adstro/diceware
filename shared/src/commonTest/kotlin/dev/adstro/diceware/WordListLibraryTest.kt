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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileHandle
import okio.FileMetadata
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import okio.Timeout
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class WordListLibraryTest {
    private val fileSystem = FakeFileSystem()

    @Test
    fun importsAPlainListNamedFromItsFileWithRollsAssignedInOrder() = runTest {
        val library = library()

        library.importText("animals.txt", plain(4))

        assertEquals(ImportState.Imported("animals"), library.importState.value)
        val custom = library.loaded().last()
        assertEquals("animals", custom.name)
        assertEquals(1296L, custom.wordCount)
        assertEquals(10.34, custom.strengthPerWordBits, 0.01)
        val wordList = library.wordList(custom.id)!!
        assertEquals("w0", wordList.resolve(listOf(1, 1, 1, 1)))
        assertEquals("w7", wordList.resolve(listOf(1, 1, 2, 2)))
        assertEquals("w1295", wordList.resolve(listOf(6, 6, 6, 6)))
    }

    @Test
    fun importsADicewareListInAnyLineOrderResolvingEachRollToItsWord() = runTest {
        val library = library()
        // Reversed, with tabs or spaces between Roll and Word and surrounding whitespace trimmed.
        val text = rolls(4).reversed().joinToString("\n") { if (it.endsWith("1")) "  $it   x$it \r" else "$it\tx$it" }

        library.importText("dice.txt", text)

        assertEquals(ImportState.Imported("dice"), library.importState.value)
        val wordList = library.wordList(library.loaded().last().id)!!
        assertEquals(4, wordList.dicePerRoll)
        assertEquals("x1111", wordList.resolve(listOf(1, 1, 1, 1)))
        assertEquals("x3526", wordList.resolve(listOf(3, 5, 2, 6)))
        assertEquals("x6666", wordList.resolve(listOf(6, 6, 6, 6)))
    }

    @Test
    fun blankLinesAndAByteOrderMarkAreNotWords() = runTest {
        val library = library()

        library.importText("bom.txt", "﻿" + plain(4).replace("\nw5\n", "\nw5\n\n   \n") + "\n")

        assertEquals(ImportState.Imported("bom"), library.importState.value)
        assertEquals("w0", library.wordList(library.loaded().last().id)!!.resolve(listOf(1, 1, 1, 1)))
    }

    @Test
    fun rejectsAPlainListThatIsNotExactly6ToTheNWords() = runTest {
        assertRejected(ImportError.WrongWordCount(1295), plain(4).substringBeforeLast("\n"))
        assertRejected(ImportError.WrongWordCount(1297), plain(4) + "\nextra")
        // 6³ is a power of six but too few Words.
        assertRejected(ImportError.WrongWordCount(216), plain(3))
        assertRejected(ImportError.WrongWordCount(0), "\n  \n")
    }

    @Test
    fun rejectsADicewareListMissingARollNamingTheRollOrWithTooFewDice() = runTest {
        // One Roll left out: 1295 Words, no repeats.
        assertRejected(ImportError.RollNotFound("1111"), diceware(4).lines().drop(1).joinToString("\n"))
        assertRejected(
            ImportError.RollNotFound("1122"),
            diceware(4).lines().filterIndexed { i, _ -> i != 7 }.joinToString("\n"),
        )
        assertRejected(ImportError.RollNotFound("6666"), diceware(4).lines().dropLast(1).joinToString("\n"))
        assertRejected(ImportError.WrongWordCount(216), diceware(3))
    }

    @Test
    fun aRollMayHaveMoreThanTwentyDice() = runTest {
        // 6²⁵ overflows a Long: the missing Roll is still named, not the dice count refused.
        val ones = "1".repeat(24)
        assertRejected(ImportError.RollNotFound(ones + "3"), "${ones}1\ta\n${ones}2\tb")
    }

    @Test
    fun aFirstLineWithoutARollInAnOtherwiseDicewareListIsAMissingRoll() = runTest {
        assertRejected(
            ImportError.BadLine(1, LineProblem.MISSING_ROLL),
            "w0\n" + diceware(4).lines().drop(1).joinToString("\n"),
        )
    }

    @Test
    fun rejectsDuplicateWordsIgnoringCaseNamingTheLine() = runTest {
        assertRejected(ImportError.DuplicateWord(11, "W3", 4), plain(4).replace("\nw10\n", "\nW3\n"))
        assertRejected(ImportError.DuplicateWord(11, "W3", 4), diceware(4).replace("\tw10\n", "\tW3\n"))
    }

    @Test
    fun rejectsWordsContainingWhitespace() = runTest {
        val spaceOnLine8 = ImportError.BadLine(8, LineProblem.WORD_HAS_WHITESPACE)
        assertRejected(spaceOnLine8, plain(4).replace("\nw7\n", "\nice cream\n"))
        assertRejected(spaceOnLine8, diceware(4).replace("\tw7\n", "\tice cream\n"))
        // Unicode whitespace too: a no-break space and an em space.
        assertRejected(spaceOnLine8, plain(4).replace("\nw7\n", "\nice\u00A0cream\n"))
        assertRejected(spaceOnLine8, diceware(4).replace("\tw7\n", "\tice\u2003cream\n"))
    }

    @Test
    fun rejectsInvalidMixedLengthMissingAndRepeatedRolls() = runTest {
        assertRejected(ImportError.BadLine(3, LineProblem.INVALID_ROLL), diceware(4).replace("1113\t", "1173\t"))
        assertRejected(ImportError.BadLine(3, LineProblem.INVALID_ROLL), diceware(4).replace("1113\t", "x113\t"))
        assertRejected(ImportError.BadLine(3, LineProblem.MIXED_ROLL_LENGTH), diceware(4).replace("1113\t", "11131\t"))
        assertRejected(ImportError.BadLine(3, LineProblem.MISSING_ROLL), diceware(4).replace("1113\t", ""))
        assertRejected(ImportError.RepeatedRoll(3, 2), diceware(4).replace("1113\t", "1112\t"))
    }

    @Test
    fun rejectsLinesTooLongToBeAWordAndTextThatIsNotUtf8() = runTest {
        assertRejected(
            ImportError.BadLine(2, LineProblem.LINE_TOO_LONG),
            plain(4).replace("\nw1\n", "\n" + "a".repeat(2000) + "\n"),
        )
        val library = library()
        val bytes = Buffer().writeUtf8("w0\n").writeByte(0xC3).writeUtf8(plain(4).substringAfter("w0"))

        library.import("bad.txt", bytes.size) { bytes }

        assertEquals(ImportState.Failed(ImportError.BadLine(2, LineProblem.NOT_TEXT)), library.importState.value)
    }

    @Test
    fun aRejectedImportLeavesNothingBehind() = runTest {
        val library = library()
        library.loaded()
        val before = fileSystem.listRecursively("/lists".toPath()).toList()

        library.importText("bad.txt", plain(4).replace("\nw7\n", "\nw1\n"))

        assertEquals(ImportState.Failed(ImportError.DuplicateWord(8, "w1", 2)), library.importState.value)
        assertEquals(3, library.wordLists.value.size)
        assertEquals(before, fileSystem.listRecursively("/lists".toPath()).toList())
    }

    @Test
    fun theSameWordsImportedAgainAreRejectedAsAlreadyImported() = runTest {
        val library = library()
        library.importText("animals.txt", plain(4))

        // Same Words in Roll order, in Diceware format this time.
        library.importText("again.txt", diceware(4))

        assertEquals(ImportState.Failed(ImportError.AlreadyImported("animals")), library.importState.value)
        assertEquals(4, library.loaded().size)
    }

    @Test
    fun anEffWordListImportedAsACustomOneIsRejectedAsAlreadyThere() = runTest {
        assertRejected(ImportError.AlreadyImportedAsEff(EffWordList.SHORT_1), effText(EffWordList.SHORT_1))
    }

    @Test
    fun customWordListsAreThereInTheNextSessionAndCanBeRenamedAndDeleted() = runTest {
        val first = library()
        first.importText("animals.txt", plain(4))
        val id = first.loaded().last().id as CustomWordListId
        first.rename(id, "  Beasts ")
        first.wordLists.first { it.last().name == "Beasts" }

        // The first session's library still has the list open; the OS allows deleting it anyway.
        fileSystem.allowDeletingOpenFiles = true
        val second = library()
        assertEquals(listOf(null, null, null, "Beasts"), second.loaded().map { it.name })
        assertEquals("w7", second.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))

        second.delete(id)

        second.wordLists.first { it.size == 3 }
        assertEquals(null, second.wordList(id))
        assertEquals(listOf("/lists/index.json".toPath()), fileSystem.list("/lists".toPath()))
        assertEquals(3, library().loaded().size)
    }

    @Test
    fun anIndexSavedByAnEarlierBuildStillLoads() = runTest {
        val first = library()
        first.importText("animals.txt", plain(4))
        val id = first.loaded().last().id as CustomWordListId
        // The index format so far: a Custom Word List has no "eff" field.
        fileSystem.write("/lists/index.json".toPath()) {
            writeUtf8("""[{"sha256":"${id.sha256}","name":"Beasts","dicePerRoll":4}]""")
        }

        fileSystem.allowDeletingOpenFiles = true
        val second = library()

        assertEquals("Beasts", second.loaded().last().name)
        assertEquals("w7", second.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))
    }

    @Test
    fun aBlankNameIsIgnored() = runTest {
        val library = library()
        library.importText("animals.txt", plain(4))
        val id = library.loaded().last().id as CustomWordListId

        library.rename(id, "   ")
        testScheduler.advanceUntilIdle()

        assertEquals("animals", library.wordLists.value.last().name)
    }

    @Test
    fun aCanceledImportImportsNothing() = runTest {
        val library = library()
        library.loaded()
        val importing = launch { library.importText("big.txt", plain(6)) }
        library.importState.first { it is ImportState.Importing && it.progress > 0 }

        library.cancelImport()
        importing.join()

        assertEquals(ImportState.Idle, library.importState.value)
        assertEquals(3, library.wordLists.value.size)
        assertEquals(emptyList(), fileSystem.list("/lists".toPath()))
    }

    @Test
    fun runningOutOfSpaceFailsCleanlyWithNothingImported() = runTest {
        val full = object : ForwardingFileSystem(fileSystem) {
            override fun sink(file: Path, mustCreate: Boolean): Sink {
                // The disk fills up once the import has written most of its files.
                if ("by-word" in file.toString()) throw IOException("No space left on device")
                return super.sink(file, mustCreate)
            }
        }
        val library = library(full)

        library.importText("big.txt", plain(6))

        assertEquals(ImportState.Failed(ImportError.StorageFailed), library.importState.value)
        assertEquals(3, library.loaded().size)
        assertEquals(emptyList(), fileSystem.list("/lists".toPath()))
    }

    @Test
    fun renamingWithAFullDiskKeepsTheNameAndReportsStorageFailed() = runTest {
        val disk = FullDisk(fileSystem)
        val library = library(disk)
        library.importText("animals.txt", plain(4))
        val id = library.loaded().last().id as CustomWordListId
        disk.full = true

        library.rename(id, "Beasts")
        library.changeState.first { it != ChangeState.Idle }

        assertEquals(ChangeState.StorageFailed, library.changeState.value)
        assertEquals("animals", library.wordLists.value.last().name)
        library.dismissChangeResult()
        assertEquals(ChangeState.Idle, library.changeState.value)
        disk.full = false
        fileSystem.allowDeletingOpenFiles = true
        assertEquals("animals", library().loaded().last().name)
    }

    @Test
    fun deletingWithAFullDiskKeepsTheListUsableAndSaved() = runTest {
        val disk = FullDisk(fileSystem)
        val library = library(disk)
        library.importText("animals.txt", plain(4))
        val id = library.loaded().last().id as CustomWordListId
        disk.full = true

        library.delete(id)
        library.changeState.first { it != ChangeState.Idle }

        assertEquals(ChangeState.StorageFailed, library.changeState.value)
        assertEquals(4, library.wordLists.value.size)
        assertEquals("w7", library.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))
        disk.full = false
        fileSystem.allowDeletingOpenFiles = true
        val next = library()
        assertEquals("animals", next.loaded().last().name)
        assertEquals("w7", next.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))
    }

    @Test
    fun aDamagedIndexStillListsTheCustomWordListsItsFilesHold() = runTest {
        val first = library()
        first.importText("animals.txt", plain(4))
        val id = first.loaded().last().id as CustomWordListId
        val index = "/lists/index.json".toPath()
        val damaged = fileSystem.read(index) { readUtf8() }.dropLast(8)
        fileSystem.write(index) { writeUtf8(damaged) }

        fileSystem.allowDeletingOpenFiles = true
        val second = library()

        assertEquals(4, second.loaded().size)
        assertEquals("w7", second.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))
        // The damaged index is kept aside, and the recovered one survives a restart.
        assertEquals(damaged, fileSystem.read("/lists/index.json.damaged".toPath()) { readUtf8() })
        assertEquals("w7", library().also { it.loaded() }.wordList(id)!!.resolve(listOf(1, 1, 2, 2)))
    }

    @Test
    fun aFileThatCanNotBeReadIsRejectedAsUnreadable() = runTest {
        val library = library()

        library.import("gone.txt", -1) { throw IOException("revoked") }

        assertEquals(ImportState.Failed(ImportError.Unreadable), library.importState.value)
    }

    @Test
    fun a6To7WordListStreamsInAndEveryRollResolvesToItsWord() = runTest {
        val library = library()
        val count = 279_936 // 6⁷

        // Generated as it is read, so the test itself never holds the list either.
        library.import("huge.txt", -1) { GeneratedPlainList(count) }

        assertEquals(ImportState.Imported("huge"), library.importState.value)
        val info = library.loaded().last()
        assertEquals(count.toLong(), info.wordCount)
        val wordList = library.wordList(info.id)!!
        assertEquals("w0", wordList.resolve(List(7) { 1 }))
        assertEquals("w${count - 1}", wordList.resolve(List(7) { 6 }))
        // Roll 3416251 is the base-6 number 2305140 = 117,780.
        assertEquals("w117780", wordList.resolve(listOf(3, 4, 1, 6, 2, 5, 1)))
    }

    @Test
    fun aCustomWordListWithATruncatedWordsFileDropsOutAtTheNextLaunch() = runTest {
        val first = library()
        first.importText("animals.txt", plain(4))
        val id = first.loaded().last().id as CustomWordListId
        val words = "/lists/${id.sha256}.words".toPath()
        val half = fileSystem.read(words) { readByteString() }.let { it.substring(0, it.size / 2) }
        fileSystem.allowDeletingOpenFiles = true
        fileSystem.allowReadsWhileWriting = true
        fileSystem.write(words) { write(half) }

        val second = library()

        assertEquals(3, second.loaded().size)
        assertEquals(null, second.wordList(id))
        // Gone for good, as if deleted, so the same list can be imported again.
        assertEquals(listOf("/lists/index.json".toPath()), fileSystem.list("/lists".toPath()))
    }

    @Test
    fun storageThatFailsAtLaunchLeavesTheEffWordListsAndLosesNoSavedList() = runTest {
        library().importText("animals.txt", plain(4))
        fileSystem.allowDeletingOpenFiles = true
        val failing = object : ForwardingFileSystem(fileSystem) {
            var failing = true

            override fun metadataOrNull(path: Path): FileMetadata? {
                if (failing) throw IOException("Input/output error")
                return super.metadataOrNull(path)
            }
        }
        val crashes = mutableListOf<Throwable>()
        val library = library(failing, crashRecording(crashes))

        assertEquals(EffWordList.entries.toList(), library.loaded().map { it.id })
        failing.failing = false
        library.importText("birds.txt", diceware(4))
        assertEquals(ImportState.Failed(ImportError.StorageFailed), library.importState.value)
        assertEquals(emptyList(), crashes)
        assertEquals("animals", library().loaded().last().name)
    }

    @Test
    fun aFileWhoseSizeCanNotBeReadEndsInAnImportError() = runTest {
        val unreadable = object : ForwardingFileSystem(fileSystem) {
            override fun metadataOrNull(path: Path): FileMetadata? {
                if (path.name == "inbox.txt") throw IOException("Operation not permitted")
                return super.metadataOrNull(path)
            }

            override fun source(file: Path): Source {
                if (file.name == "inbox.txt") throw IOException("Operation not permitted")
                return super.source(file)
            }
        }
        val library = library(unreadable)

        library.importFile("/inbox.txt", "inbox.txt")

        assertEquals(ImportState.Failed(ImportError.Unreadable), library.importState.value)
    }

    @Test
    fun deletingWithAFullDiskWhenTheListCanNotBeReopenedReportsStorageFailed() = runTest {
        val disk = object : ForwardingFileSystem(fileSystem) {
            var failing = false

            override fun atomicMove(source: Path, target: Path) {
                if (failing) throw IOException("No space left on device")
                super.atomicMove(source, target)
            }

            override fun openReadOnly(file: Path): FileHandle {
                if (failing) throw IOException("Too many open files")
                return super.openReadOnly(file)
            }
        }
        val crashes = mutableListOf<Throwable>()
        val library = library(disk, crashRecording(crashes))
        library.importText("animals.txt", plain(4))
        val id = library.loaded().last().id as CustomWordListId
        disk.failing = true

        library.delete(id)
        library.changeState.first { it != ChangeState.Idle }

        assertEquals(ChangeState.StorageFailed, library.changeState.value)
        assertEquals(emptyList(), crashes)
    }

    @Test
    fun anImportStartedWhileAnotherRunsIsImportedAfterIt() = runTest {
        val library = library()
        library.loaded()

        val first = launch { library.importText("big.txt", plain(6)) }
        library.importState.first { it is ImportState.Importing }
        library.importText("birds.txt", diceware(4))

        assertEquals(ImportState.Imported("birds"), library.importState.value)
        first.join()
        assertEquals(listOf("big", "birds"), library.wordLists.value.drop(3).map { it.name })
    }

    @Test
    fun wordsWithLettersBeyondAsciiResolveWholeNowAndInTheNextSession() = runTest {
        // Multi-byte UTF-8 Words, each followed by an ASCII one, so a Word's bytes and characters differ.
        val words = listOf("café", "naïve", "日本", "😀")
        val text = plain(4).lines().mapIndexed { i, w -> if (i < words.size) words[i] else w }.joinToString("\n")
        val first = library()
        first.importText("accents.txt", text)
        val id = first.loaded().last().id

        assertEquals(ImportState.Imported("accents"), first.importState.value)
        for (library in listOf(first, library().also { it.loaded() })) {
            val wordList = library.wordList(id) ?: error("not listed")
            assertEquals(words, (1..4).map { wordList.resolve(listOf(1, 1, 1, it)) })
            assertEquals("w4", wordList.resolve(listOf(1, 1, 1, 5)))
            assertEquals("w1295", wordList.resolve(listOf(6, 6, 6, 6)))
        }
    }

    @Test
    fun aWordMayBeUpTo1024BytesLong() = runTest {
        val longest = "a".repeat(1024)
        val library = library()

        library.importText("long.txt", plain(4).replace("\nw1\n", "\n$longest\n"))

        assertEquals(ImportState.Imported("long"), library.importState.value)
        assertEquals(longest, library.wordList(library.loaded().last().id)!!.resolve(listOf(1, 1, 1, 2)))
        assertRejected(
            ImportError.BadLine(2, LineProblem.LINE_TOO_LONG),
            plain(4).replace("\nw1\n", "\n${longest}a\n"),
        )
    }

    @Test
    fun theNameIsTheFileNameWithoutItsFolderOrLastExtension() = runTest {
        val library = library()
        val names = mapOf(
            "/storage/Download/birds.txt" to "birds",
            "my.animal.words.txt" to "my.animal.words",
            ".hidden" to ".hidden",
            "README" to "README",
            "x".repeat(150) + ".txt" to "x".repeat(100),
        )

        for ((i, fileName) in names.keys.withIndex()) {
            library.importText(fileName, plain(4).replace("w", "v$i-"))
        }

        assertEquals(names.values.toList(), library.loaded().drop(3).map { it.name })
    }

    @Test
    fun renamingAndDeletingChangeOnlyThatWordList() = runTest {
        val library = library()
        library.importText("animals.txt", plain(4))
        library.importText("birds.txt", plain(4).replace("w", "b"))
        library.importText("fish.txt", plain(4).replace("w", "f"))
        val (animals, birds, fish) = library.loaded().drop(3).map { it.id as CustomWordListId }

        library.rename(birds, "x".repeat(150))
        library.delete(animals)
        library.wordLists.first { it.size == 5 }

        assertEquals(listOf("x".repeat(100), "fish"), library.wordLists.value.drop(3).map { it.name })
        assertEquals("b0", library.wordList(birds)!!.resolve(listOf(1, 1, 1, 1)))
        assertEquals("f0", library.wordList(fish)!!.resolve(listOf(1, 1, 1, 1)))
        assertEquals(null, library.wordList(animals))
    }

    @Test
    fun aRollWithADieOutsideOneToSixIsRejectedNotResolvedToAnotherWord() = runTest {
        val library = library()
        library.importText("animals.txt", plain(4))
        val custom = library.wordList(library.loaded().last().id)!!

        for (wordList in listOf(library.wordList(EffWordList.LARGE), custom)) {
            for (roll in listOf(listOf(1, 1, 1, 7), listOf(0, 1, 1, 1), listOf(1, 1, 2, -1))) {
                assertFailsWith<IllegalArgumentException> { wordList.resolve(roll) }
            }
        }
    }

    @Test
    fun whatAnInterruptedImportOrUpdateCheckLeftIsClearedAtLaunch() = runTest {
        val importing = "/lists/importing".toPath()
        val effUpdate = "/lists/eff-update/LARGE".toPath()
        for (dir in listOf(importing, effUpdate)) {
            fileSystem.createDirectories(dir)
            fileSystem.write(dir / "words") { writeUtf8("half a list") }
        }

        library().loaded()

        assertEquals(emptyList(), fileSystem.list("/lists".toPath()))
    }

    @Test
    fun dismissingWhileAnImportRunsKeepsShowingItsProgress() = runTest {
        val library = library()
        library.loaded()
        val running = launch { library.importText("big.txt", plain(6)) }
        library.importState.first { it is ImportState.Importing }

        library.dismissImportResult()

        assertIs<ImportState.Importing>(library.importState.value)
        running.join()
        assertEquals(ImportState.Imported("big"), library.importState.value)
        library.dismissImportResult()
        assertEquals(ImportState.Idle, library.importState.value)
    }

    @Test
    fun aListTooBigToSortInMemoryIsStillPutInRollOrderAndCheckedForDuplicates() = runTest {
        // 6⁶ = 46,656 Words: more than one sorted run on disk, so the runs must be merged in order.
        val library = library()

        library.importText("big.txt", diceware(6).lines().reversed().joinToString("\n"))

        val wordList = library.wordList(library.loaded().last().id)!!
        assertEquals("w0", wordList.resolve(List(6) { 1 }))
        assertEquals("w7781", wordList.resolve(listOf(2, 1, 1, 1, 1, 6)))
        assertEquals("w46655", wordList.resolve(List(6) { 6 }))
        // Line 2's Word again on line 40,001, which lands in a later run.
        assertRejected(ImportError.DuplicateWord(40001, "w1", 2), plain(6).replace("\nw40000\n", "\nw1\n"))
    }

    private suspend fun TestScope.assertRejected(expected: ImportError, text: String) {
        val library = library()
        library.importText("list.txt", text)
        assertEquals(ImportState.Failed(expected), library.importState.value)
    }

    private fun TestScope.library(
        fileSystem: FileSystem = this@WordListLibraryTest.fileSystem,
        scope: CoroutineScope = backgroundScope,
    ) = WordListLibrary(
        { EffWordList.entries.associateWith { WordList.parse(effText(it)) } },
        fileSystem,
        "/lists".toPath(),
        scope,
        StandardTestDispatcher(testScheduler),
    )

    /** A scope like the app's, where a failure nobody catches would crash the app; here it lands in [crashes]. */
    private fun TestScope.crashRecording(crashes: MutableList<Throwable>) = CoroutineScope(
        backgroundScope.coroutineContext + SupervisorJob() + CoroutineExceptionHandler { _, e -> crashes += e },
    )

    private fun effText(list: EffWordList) = rolls(4).joinToString("\n") { "$it\t${list.name}$it" }

    private suspend fun WordListLibrary.loaded() = wordLists.first { it.isNotEmpty() }

    private suspend fun WordListLibrary.importText(fileName: String, text: String) =
        import(fileName, text.length.toLong()) { Buffer().writeUtf8(text) }

    /** One Word per line for 6ⁿ Words: w0, w1, … */
    private fun plain(dice: Int) = (0 until pow6(dice)).joinToString("\n") { "w$it" }

    /** Diceware format in Roll order: `1111\tw0`, `1112\tw1`, … */
    private fun diceware(dice: Int) = rolls(dice).withIndex().joinToString("\n") { (i, roll) -> "$roll\tw$i" }

    private fun pow6(n: Int) = (1..n).fold(1) { acc, _ -> acc * 6 }

    private fun rolls(dice: Int): List<String> =
        if (dice == 0) listOf("") else rolls(dice - 1).flatMap { prefix -> (1..6).map { prefix + it } }
}

/** A plain-format list of [count] Words (w0, w1, …) produced as it is read. */
private class GeneratedPlainList(private val count: Int) : Source {
    private var next = 0

    override fun read(sink: Buffer, byteCount: Long): Long {
        if (next == count) return -1
        val start = sink.size
        while (next < count && sink.size - start < byteCount - 16) sink.writeUtf8("w${next++}\n")
        return sink.size - start
    }

    override fun timeout() = Timeout.NONE

    override fun close() = Unit
}
