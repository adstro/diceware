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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.buffer
import okio.use

/** One saved Word List: a Custom Word List, or an updated copy of an EFF Word List from eff.org. */
internal sealed interface IndexEntry {
    val sha256: String
    val dicePerRoll: Int

    data class Custom(override val sha256: String, val name: String, override val dicePerRoll: Int) : IndexEntry

    data class EffCopy(override val sha256: String, override val dicePerRoll: Int, val wordList: EffWordList) :
        IndexEntry
}

/** An [IndexEntry] as `index.json` has always stored it: [eff] is set only for an EFF Word List copy. */
@Serializable
private data class SavedEntry(
    val sha256: String,
    val name: String,
    val dicePerRoll: Int,
    val eff: EffWordList? = null,
) {
    fun toEntry(): IndexEntry =
        eff?.let { IndexEntry.EffCopy(sha256, dicePerRoll, it) } ?: IndexEntry.Custom(sha256, name, dicePerRoll)
}

private fun IndexEntry.toSaved() = when (this) {
    is IndexEntry.Custom -> SavedEntry(sha256, name, dicePerRoll)
    is IndexEntry.EffCopy -> SavedEntry(sha256, "", dicePerRoll, wordList)
}

internal const val INDEX_FILE = "index.json"
internal const val DAMAGED_INDEX_FILE = "$INDEX_FILE.damaged"
private const val RECOVERED_NAME_HASH_LENGTH = 8
internal const val STAGING_DIR = "importing"
internal const val EFF_STAGING_DIR = "eff-update"

/** The files [stageWordList] writes for every Word List. */
internal val WORD_LIST_FILES = listOf(WORDS_FILE, OFFSETS_FILE)

/** The name a saved Word List's [file] (one of [WORD_LIST_FILES]) has: `<sha256>.<file>`. */
internal fun wordListFileName(sha256: String, file: String) = "$sha256.$file"

/**
 * The Word Lists saved in [directory]: `index.json` naming them, beside the files of each. Change it only
 * under [lock]; the index is replaced atomically, so it never names files that aren't there.
 */
internal class WordListIndex(val fileSystem: FileSystem, val directory: Path) {
    val lock = Mutex()
    val entries = MutableStateFlow<List<IndexEntry>>(emptyList())

    // Saving before the index was read would drop every saved Word List and delete its files.
    private var isRead = false

    /** Reads the saved index, clearing whatever an interrupted import, check or deletion left behind. */
    fun load(): List<IndexEntry> {
        fileSystem.createDirectories(directory)
        fileSystem.deleteRecursively(directory / STAGING_DIR)
        fileSystem.deleteRecursively(directory / EFF_STAGING_DIR)
        val saved = read() ?: recover()
        entries.value = saved
        isRead = true
        deleteFilesNotIn(saved)
        return saved
    }

    /** Saves [list] as the index, deleting the files of Word Lists no longer in it. */
    fun save(list: List<IndexEntry>) {
        if (!isRead) throw IOException("Word List index was not read")
        write(list)
        entries.value = list
        deleteFilesNotIn(list)
    }

    /** Moves a validated file in; one with the same name already holds the same Words, so it is kept. */
    fun moveIn(file: Path, name: String) {
        if (!fileSystem.exists(directory / name)) fileSystem.atomicMove(file, directory / name)
    }

    fun open(entry: IndexEntry) = DiskWordList(entry.dicePerRoll, fileSystem, directory, entry.sha256)

    /** [open], or null if the files can't be opened now: the Word List is then out of use until the next launch. */
    fun openOrNull(entry: IndexEntry): DiskWordList? = try {
        open(entry)
    } catch (e: IOException) {
        null
    }

    private fun write(list: List<IndexEntry>) {
        val temporary = directory / "$INDEX_FILE.tmp"
        fileSystem.write(temporary) { writeUtf8(Json.encodeToString(list.map { it.toSaved() })) }
        fileSystem.atomicMove(temporary, directory / INDEX_FILE)
    }

    /** The saved index without Word Lists whose files are missing or damaged, or null if the index is damaged. */
    private fun read(): List<IndexEntry>? {
        if (!fileSystem.exists(directory / INDEX_FILE)) return emptyList()
        return runCatching {
            Json.decodeFromString<List<SavedEntry>>(fileSystem.read(directory / INDEX_FILE) { readUtf8() })
        }.getOrNull()?.map { it.toEntry() }?.filter { isWhole(it.sha256, it.dicePerRoll) }
    }

    /**
     * Whether a Word List's files are both there and whole, as [stageWordList] wrote them: an offset before the
     * first Word and after each of the 6ⁿ, the last of which is where the Words end.
     */
    private fun isWhole(sha256: String, dicePerRoll: Int): Boolean {
        val offsets = directory / wordListFileName(sha256, OFFSETS_FILE)
        val offsetsSize = (pow6(dicePerRoll) + 1) * Long.SIZE_BYTES
        if (fileSystem.metadataOrNull(offsets)?.size != offsetsSize) return false
        val wordsSize = fileSystem.metadataOrNull(directory / wordListFileName(sha256, WORDS_FILE))?.size
        val end = fileSystem.openReadOnly(offsets).use { handle ->
            handle.source(offsetsSize - Long.SIZE_BYTES).buffer().use { it.readLong() }
        }
        return wordsSize == end
    }

    /**
     * Lists every complete Word List file pair found, as Custom Word Lists, when the index is damaged: the files
     * hold all the Words, only the names were in the index. The damaged index is kept as [DAMAGED_INDEX_FILE]
     * and replaced with the recovered one, best effort: if that fails the index stays damaged and the next launch
     * recovers again, so no file is ever deleted for lack of an index.
     */
    private fun recover(): List<IndexEntry> {
        val recovered = fileSystem.list(directory).mapNotNull { file ->
            val sha256 = file.name.removeSuffix(".$WORDS_FILE").takeIf { it != file.name } ?: return@mapNotNull null
            val offsets = fileSystem.metadataOrNull(directory / wordListFileName(sha256, OFFSETS_FILE))?.size
            // The offsets file holds one 8-byte offset before the first Word and one after each.
            val dicePerRoll = offsets?.let { exactLog6(it / Long.SIZE_BYTES - 1) }
                ?.takeIf { isWhole(sha256, it) } ?: return@mapNotNull null
            IndexEntry.Custom(sha256, "Recovered ${sha256.take(RECOVERED_NAME_HASH_LENGTH)}", dicePerRoll)
        }
        runCatching {
            fileSystem.copy(directory / INDEX_FILE, directory / DAMAGED_INDEX_FILE)
            write(recovered)
        }
        return recovered
    }

    /** Removes Word List files a deletion or interrupted import left behind. */
    private fun deleteFilesNotIn(list: List<IndexEntry>) {
        val keep = list.flatMap { entry -> WORD_LIST_FILES.map { wordListFileName(entry.sha256, it) } }.toSet() +
            INDEX_FILE + DAMAGED_INDEX_FILE
        // Best effort: whatever can't be deleted now is retried at the next launch.
        fileSystem.list(directory)
            .filter { it.name !in keep && it.name != STAGING_DIR && it.name != EFF_STAGING_DIR }
            .forEach { runCatching { fileSystem.delete(it) } }
    }
}
