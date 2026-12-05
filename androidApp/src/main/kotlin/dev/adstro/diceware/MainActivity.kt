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

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.IOException
import okio.source
import kotlin.coroutines.CoroutineContext

@Serializable
data object GeneratorRoute : NavKey

@Serializable
data object WordListsRoute : NavKey

@Serializable
data object AboutRoute : NavKey

@Serializable
data object DiceEntryRoute : NavKey

class MainActivity : ComponentActivity() {
    private val viewModel: GeneratorViewModel by viewModels()
    private var showWordLists by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        importFrom(intent)
    }

    /**
     * Imports a file shared to the app ("Open with" or the share sheet). The intent is untrusted: only a
     * content:// URI is read, as a stream, and the file goes through the core's full validation.
     */
    private fun importFrom(intent: Intent?) {
        // Recents relaunches a task with the intent that started it; that file was already imported.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data

            // A malformed extra from another app must not crash us.
            Intent.ACTION_SEND -> runCatching {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            }.getOrNull()

            else -> null
        } ?: return
        if (viewModel.import(uri)) showWordLists = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Keeps the Passphrase out of screenshots, screen recordings and the recent-apps thumbnail.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // A restored activity already handled its intent before it was recreated.
        if (savedInstanceState == null) importFrom(intent)
        setContent { DicewareTheme { Navigation() } }
    }

    @Composable
    private fun Navigation() {
        val generator = viewModel.generator
        val backStack = rememberNavBackStack(GeneratorRoute)
        if (showWordLists) {
            SideEffect {
                if (backStack.lastOrNull() != WordListsRoute) backStack.add(WordListsRoute)
                showWordLists = false
            }
        }
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            entryProvider = entryProvider {
                entry<GeneratorRoute> { GeneratorEntry(generator, backStack) }
                entry<WordListsRoute> {
                    val library = generator.library
                    val wordLists by library.wordLists.collectAsStateWithLifecycle()
                    val importState by library.importState.collectAsStateWithLifecycle()
                    val effUpdateState by library.effUpdateState.collectAsStateWithLifecycle()
                    val changeState by library.changeState.collectAsStateWithLifecycle()
                    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                        uri?.let(viewModel::import)
                    }
                    WordListsScreen(wordLists, importState, effUpdateState, onAction = { action ->
                        when (action) {
                            WordListsAction.NavigateUp -> backStack.removeLastOrNull()
                            WordListsAction.Import -> pickFile.launch(arrayOf("text/*"))
                            WordListsAction.CancelImport -> library.cancelImport()
                            WordListsAction.DismissImportResult -> library.dismissImportResult()
                            is WordListsAction.Rename -> library.rename(action.id, action.name)
                            is WordListsAction.Delete -> library.delete(action.id)
                            WordListsAction.CheckForUpdates -> viewModel.checkForEffUpdates()
                            WordListsAction.ApplyUpdate -> library.applyEffUpdate()
                            WordListsAction.DismissUpdate -> library.dismissEffUpdate()
                            WordListsAction.RestoreBundledWordLists -> library.restoreBundledEffWordLists()
                        }
                    })
                    ChangeResult(changeState, library::dismissChangeResult)
                }
                entry<DiceEntryRoute> {
                    val entry by generator.diceEntry.collectAsStateWithLifecycle()
                    val state by generator.state.collectAsStateWithLifecycle()
                    DiceEntryScreen(
                        entry.takeIf { state != GeneratorState.Loading },
                        onDie = generator::enterDie,
                        onRemoveLastDie = generator::removeLastDie,
                        onNavigateUp = { backStack.removeLastOrNull() },
                    )
                }
                entry<AboutRoute> { AboutScreen(onNavigateUp = { backStack.removeLastOrNull() }) }
            },
        )
    }

    @Composable
    private fun GeneratorEntry(generator: Generator, backStack: NavBackStack<NavKey>) {
        val state by generator.state.collectAsStateWithLifecycle()
        val options by generator.options.collectAsStateWithLifecycle()
        val wordLists by generator.library.wordLists.collectAsStateWithLifecycle()
        val openWordLists = dropUnlessResumed { backStack.add(WordListsRoute) }
        val openAbout = dropUnlessResumed { backStack.add(AboutRoute) }
        val enterDice = dropUnlessResumed {
            generator.startDiceEntry()
            backStack.add(DiceEntryRoute)
        }
        GeneratorScreen(
            state,
            onAction = { action ->
                when (action) {
                    GeneratorAction.Regenerate -> generator.regenerate()
                    is GeneratorAction.Copy -> copySensitive(action.passphrase)
                    GeneratorAction.OpenWordLists -> openWordLists()
                    GeneratorAction.OpenAbout -> openAbout()
                    GeneratorAction.EnterDice -> enterDice()
                }
            },
            diceMode = options.mode == Mode.DICE,
        ) { modifier -> OptionsControls(options, wordLists, onChange = generator::change, modifier = modifier) }
    }
}

/** Keeps the core's Generator, and so the shown Passphrase, across configuration changes. */
// @JvmOverloads keeps the (Application) constructor that the default ViewModel factory looks up.
class GeneratorViewModel @JvmOverloads constructor(
    application: Application,
    private val ioContext: CoroutineContext = Dispatchers.IO,
) : AndroidViewModel(application) {
    val generator: Generator = createGenerator(
        // Called by the core off the main thread.
        { application.assets.open(it.fileName).bufferedReader().use { reader -> reader.readText() } },
        application.filesDir.resolve("diceware.preferences_pb").absolutePath,
        // App-private, and excluded from backup and device transfer by res/xml/data_extraction_rules.xml.
        application.filesDir.resolve(WORD_LISTS_DIR).absolutePath,
        viewModelScope,
    )

    /**
     * Imports the document at [uri] as a Custom Word List; false if it was refused unread. Only content://
     * URIs of other apps are read: a file:// URI, or one of this app's own providers, could reach its private files.
     */
    fun import(uri: Uri): Boolean {
        val app = getApplication<Application>()
        // Package visibility hides most other apps' providers (null), so only a match with this app refuses the URI.
        val provider = uri.authority?.let { app.packageManager.resolveContentProvider(it, 0) }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || provider?.packageName == app.packageName) return false
        val resolver = app.contentResolver
        viewModelScope.launch {
            val (name, size) = withContext(ioContext) { nameAndSize(resolver, uri) }
            generator.library.import(name, size) {
                resolver.openInputStream(uri)?.source() ?: throw IOException("No stream for the picked file")
            }
        }
        return true
    }

    /** Only ever called from the user's tap on "Check for updates". */
    fun checkForEffUpdates() {
        viewModelScope.launch { generator.library.checkForEffUpdates() }
    }

    private fun nameAndSize(resolver: ContentResolver, uri: Uri): Pair<String, Long> = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (!it.moveToFirst()) return@use null
            val name = if (it.isNull(0)) "" else it.getString(0)
            val size = if (it.isNull(1)) -1L else it.getLong(1)
            name to size
        }
    }.getOrNull() ?: ("" to -1L)
}

const val WORD_LISTS_DIR = "wordlists"

private const val CLIPBOARD_LIFETIME_MS = 60_000L

// ClipDescription.EXTRA_IS_SENSITIVE is only declared from Android 13, but keyboards read the key on every version.
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

/**
 * Copies [passphrase] marked sensitive, so Android 13+ hides it from the clipboard preview and keyboards keep it out
 * of their history, then clears it after about 60 seconds unless something else was copied since.
 */
private fun Context.copySensitive(passphrase: String) {
    val clip = ClipData.newPlainText(getString(R.string.passphrase_clip_label), passphrase)
    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    // Android 13+ confirms copies itself; older versions show nothing.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    // An alarm, not a timer in the app: Android freezes a backgrounded app, which is when the user pastes elsewhere.
    // It is inexact (no exact-alarm permission), so it can fire somewhat after 60 seconds. A later copy replaces it.
    val clear = PendingIntent.getBroadcast(
        this,
        0,
        Intent(this, ClearClipboardReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    getSystemService(AlarmManager::class.java)
        .set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CLIPBOARD_LIFETIME_MS, clear)
}

/** Clears a Passphrase this app copied. Not exported: only the app's own alarm reaches it. */
class ClearClipboardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        // Android 10+ hides the clipboard from an app in the background (null), so then it can't be checked and is
        // cleared anyway: a later copy in another app is lost rather than the Passphrase left behind.
        val clip = clipboard.primaryClip
        if (clip == null || clip.description.label == context.getString(R.string.passphrase_clip_label)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
