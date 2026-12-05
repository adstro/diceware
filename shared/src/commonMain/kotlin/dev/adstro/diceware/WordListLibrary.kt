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

import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.ForwardingSource
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import okio.buffer
import okio.use
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** Word Lists screen state for an import. */
sealed interface ImportState {
    data object Idle : ImportState

    /** [progress] runs from 0 to 1. */
    data class Importing(val progress: Double) : ImportState

    data class Imported(val name: String) : ImportState

    data class Failed(val error: ImportError) : ImportState
}

/** Word Lists screen state for a rename, delete or restore of the bundled EFF Word Lists. */
sealed interface ChangeState {
    data object Idle : ChangeState

    /** Saving failed, most likely out of storage space; nothing was changed. */
    data object StorageFailed : ChangeState
}

private const val MAX_NAME_LENGTH = 100

/**
 * Every Word List: the bundled EFF Word Lists plus Custom Word Lists imported into [directory], which the apps
 * keep app-private and out of cloud backup. Disk work runs on [ioContext], never the caller's thread.
 */
// One public function per Word Lists action: this class is the core's API for them, by design (the spec's single
// test seam).
@Suppress("TooManyFunctions")
class WordListLibrary(
    private val bundled: () -> Map<EffWordList, WordList>,
    private val fileSystem: FileSystem,
    private val directory: Path,
    private val scope: CoroutineScope,
    private val ioContext: CoroutineContext = Dispatchers.IO,
    httpEngine: () -> HttpClientEngine = ::platformHttpEngine,
) {
    private val index = WordListIndex(fileSystem, directory)
    private val eff = EffWordLists(index, scope, ioContext, httpEngine, ::awaitLoaded, ::publish)
    private val custom = MutableStateFlow<Map<CustomWordListId, DiskWordList>>(emptyMap())
    private val loaded = CompletableDeferred<Unit>()

    // Imports run one at a time: they share the staging directory.
    private val importQueue = Mutex()

    /** The running import, which [cancelImport] cancels; set on [ioContext], read on the caller's thread. */
    @Volatile
    private var importJob: Job? = null

    private val mutableWordLists = MutableStateFlow<List<WordListInfo>>(emptyList())

    /** Word Lists screen state: every Word List in the order shown, EFF first; empty until loaded. */
    val wordLists: StateFlow<List<WordListInfo>> = mutableWordLists.asStateFlow()

    private val mutableImportState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = mutableImportState.asStateFlow()

    private val mutableChangeState = MutableStateFlow<ChangeState>(ChangeState.Idle)
    val changeState: StateFlow<ChangeState> = mutableChangeState.asStateFlow()

    val effUpdateState: StateFlow<EffUpdateState> = eff.state

    init {
        scope.launch {
            withContext(ioContext) {
                val bundledLists = bundled()
                // Storage that fails now leaves just the bundled lists this session; nothing saved is touched.
                val saved = try {
                    index.load()
                } catch (e: IOException) {
                    emptyList()
                }
                eff.load(bundledLists, saved)
                custom.value = saved.filterIsInstance<IndexEntry.Custom>()
                    .mapNotNull { entry -> index.openOrNull(entry)?.let { CustomWordListId(entry.sha256) to it } }
                    .toMap()
            }
            publish()
            loaded.complete(Unit)
        }
    }

    internal suspend fun awaitLoaded() = loaded.await()

    /** The Word List to resolve Rolls against, or null if there is no such list (any more). */
    fun wordList(id: WordListId): WordList? = when (id) {
        is EffWordList -> eff.inUse(id)
        is CustomWordListId -> custom.value[id]
    }

    /** An EFF Word List is always there: a bundled one stands in for any copy not yet updated from eff.org. */
    internal fun wordList(id: EffWordList): WordList = eff.inUse(id)

    /** Takes a Word List whose files went bad out of use until the next launch, which checks them again. */
    internal fun drop(damaged: WordListDamaged) {
        custom.update { it.filterValues { list -> list !== damaged.wordList } }
        eff.drop(damaged.wordList)
        publish()
    }

    /**
     * Imports a Custom Word List named after [fileName] from the untrusted [open]ed source of [sizeBytes]
     * (≤ 0 if unknown), updating [importState]; returns once it is imported, rejected or canceled.
     * One started while another is running waits for it, then runs.
     */
    suspend fun import(fileName: String, sizeBytes: Long, open: () -> Source) = scope.launch(ioContext) {
        importQueue.withLock {
            importJob = coroutineContext.job
            mutableImportState.value = ImportState.Importing(0.0)
            val staging = directory / STAGING_DIR
            try {
                awaitLoaded()
                fileSystem.deleteRecursively(staging)
                fileSystem.createDirectories(staging)
                val staged = UnreadableSource(openOrReject(open)).buffer().use { source ->
                    stageWordList(source, sizeBytes, fileSystem, staging) {
                        mutableImportState.value = ImportState.Importing(it)
                    }
                }
                val name = nameOf(fileName)
                index.lock.withLock {
                    duplicateOf(staged.sha256)?.let { throw WordListRejected(it) }
                    for (file in WORD_LIST_FILES) index.moveIn(staging / file, wordListFileName(staged.sha256, file))
                    val entry = IndexEntry.Custom(staged.sha256, name, staged.dicePerRoll)
                    index.save(index.entries.value + entry)
                    custom.update { it + (CustomWordListId(entry.sha256) to index.open(entry)) }
                }
                publish()
                mutableImportState.value = ImportState.Imported(name)
            } catch (e: WordListRejected) {
                mutableImportState.value = ImportState.Failed(e.error)
            } catch (e: IOException) {
                mutableImportState.value = ImportState.Failed(ImportError.StorageFailed)
            } catch (e: CancellationException) {
                mutableImportState.value = ImportState.Idle
                throw e
            } finally {
                withContext(NonCancellable) { runCatching { fileSystem.deleteRecursively(staging) } }
            }
        }
    }.join()

    /** [import] of the file at [path], for iOS, which hands the app file URLs. */
    suspend fun importFile(path: String, fileName: String) {
        val file = path.toPath()
        // An unknown size only costs the progress bar; a file that can't be read is rejected by the import.
        val size = try {
            fileSystem.metadataOrNull(file)?.size
        } catch (e: IOException) {
            null
        }
        import(fileName, size ?: -1) { fileSystem.source(file) }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    /** Back to [ImportState.Idle] once the user has seen an import's result. */
    fun dismissImportResult() {
        mutableImportState.update { if (it is ImportState.Importing) it else ImportState.Idle }
    }

    /** Back to [ChangeState.Idle] once the user has seen that a change failed. */
    fun dismissChangeResult() {
        mutableChangeState.value = ChangeState.Idle
    }

    /** Renames a Custom Word List; a blank name is ignored. EFF Word Lists can't be renamed. */
    fun rename(id: CustomWordListId, name: String) {
        val newName = name.trim().take(MAX_NAME_LENGTH)
        if (newName.isEmpty()) return
        changeIndex { list ->
            list.map { if (it is IndexEntry.Custom && it.sha256 == id.sha256) it.copy(name = newName) else it }
        }
    }

    /** Deletes a Custom Word List; if it was the Selected Word List the Generator falls back to EFF Large. */
    fun delete(id: CustomWordListId) {
        // Closed on the caller's thread, the one that rolls, so no Roll can be reading it.
        val closed = custom.getAndUpdate { it - id }[id]
        closed?.close()
        changeIndex(undo = {
            // Still saved, so still there: open it again.
            if (closed != null) {
                index.entries.value.firstOrNull { it.sha256 == id.sha256 }
                    ?.let(index::openOrNull)
                    ?.let { list -> custom.update { it + (id to list) } }
            }
        }) { list -> list.filterNot { it is IndexEntry.Custom && it.sha256 == id.sha256 } }
    }

    /**
     * Downloads the EFF Word Lists from eff.org, validating each like an import, and compares them with the
     * ones in use, updating [effUpdateState]; returns once done. Only ever called when the user asks.
     */
    suspend fun checkForEffUpdates() = eff.check()

    /** Replaces the EFF Word Lists the last check found changed with the downloaded ones. */
    fun applyEffUpdate() = eff.apply()

    /** Back to [EffUpdateState.Idle], dropping an update the user did not apply. */
    fun dismissEffUpdate() = eff.dismiss()

    /** Goes back to the EFF Word Lists bundled with the app, removing any updated copies. */
    fun restoreBundledEffWordLists() {
        eff.closeCopies()
        changeIndex(undo = eff::reopenCopies) { list -> list.filterIsInstance<IndexEntry.Custom>() }
    }

    private fun duplicateOf(sha256: String): ImportError? =
        EffWordList.entries.firstOrNull { eff.sha256InUse(it) == sha256 }?.let(ImportError::AlreadyImportedAsEff)
            ?: customEntries().firstOrNull { it.sha256 == sha256 }?.let { ImportError.AlreadyImported(it.name) }

    private fun customEntries() = index.entries.value.filterIsInstance<IndexEntry.Custom>()

    /** Saves the index [change]d. On a storage failure nothing changes: [undo] reopens what was closed. */
    private fun changeIndex(undo: () -> Unit = {}, change: (List<IndexEntry>) -> List<IndexEntry>) {
        scope.launch {
            withContext(ioContext) {
                awaitLoaded()
                try {
                    index.lock.withLock { index.save(change(index.entries.value)) }
                } catch (e: IOException) {
                    undo()
                    mutableChangeState.value = ChangeState.StorageFailed
                }
            }
            publish()
        }
    }

    private fun publish() {
        // Only the lists in use: one whose files couldn't be opened stays saved but out of the list.
        mutableWordLists.value = eff.infos() + customEntries()
            .filter { CustomWordListId(it.sha256) in custom.value }
            .map { wordListInfo(CustomWordListId(it.sha256), it.name, it.dicePerRoll) }
    }
}

/** The file name without its extension, as typed by whoever made the file. */
private fun nameOf(fileName: String): String {
    val base = fileName.substringAfterLast('/').trim()
    val name = (if ('.' in base.drop(1)) base.substringBeforeLast('.') else base).trim()
    return name.ifEmpty { base }.ifEmpty { "Word List" }.take(MAX_NAME_LENGTH)
}

/** Opens the file to import; the platform can fail in its own ways, and each means the file can't be read. */
@Suppress("TooGenericExceptionCaught")
private fun openOrReject(open: () -> Source): Source = try {
    open()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw WordListRejected(ImportError.Unreadable)
}

/** Read failures of the imported file are the file's fault, not a lack of storage space. */
private class UnreadableSource(delegate: Source) : ForwardingSource(delegate) {
    override fun read(sink: okio.Buffer, byteCount: Long): Long = try {
        super.read(sink, byteCount)
    } catch (e: IOException) {
        throw WordListRejected(ImportError.Unreadable)
    }
}
