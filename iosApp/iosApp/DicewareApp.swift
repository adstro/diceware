// Copyright 2026 Adam Stroud
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     https://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

import FirebaseCore
import Foundation
// Kotlin classes are not Sendable; the core does its own threading.
@preconcurrency import Shared
import SwiftUI

@main
struct DicewareApp: App {
    @State private var generator: Generator
    @State private var showingWordLists = false

    init() {
        #if DEBUG
        UITestHooks.resetIfAsked()
        #endif
        _generator = State(initialValue: Self.makeGenerator())
        // Collection follows the build configuration (Info.plist); the config file is copied in per configuration.
        // With collection off Firebase isn't started at all, because Analytics still registers an installation.
        if Bundle.main.object(forInfoDictionaryKey: "FirebaseCrashlyticsCollectionEnabled") as? String == "YES" {
            FirebaseApp.configure()
            CrashReportingKt.installCrashReporting()
        }
    }

    var body: some Scene {
        WindowGroup {
            GeneratorView(generator: generator, showingWordLists: $showingWordLists)
                .modifier(PrivacyCover())
                // "Open in…" from another app: the system hands over a copy in the app's Inbox.
                .onOpenURL(perform: open)
                #if DEBUG
                .task { if let url = UITestHooks.fileToOpen { open(url) } }
                #endif
        }
    }

    private func open(_ url: URL) {
        showingWordLists = true
        Task { await Self.importFile(at: url, into: generator.library) }
    }

    /// Imports a file the user picked or opened in the app; the file is untrusted, so the core validates
    /// all of it. Inbox copies from "Open in…" are deleted afterwards.
    static func importFile(at url: URL, into library: WordListLibrary) async {
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped { url.stopAccessingSecurityScopedResource() }
            if url.deletingLastPathComponent().lastPathComponent == "Inbox" {
                try? FileManager.default.removeItem(at: url)
            }
        }
        try? await library.importFile(path: url.path, fileName: url.lastPathComponent)
    }

    /// Only ever called from the user's tap on "Check for updates"; the core reports the outcome as state.
    static func checkForEffUpdates(in library: WordListLibrary) async {
        try? await library.checkForEffUpdates()
    }

    /// The core Generator over the bundled EFF Word Lists and the Custom Word Lists in `wordListsPath`,
    /// rolled by SecRandomCopyBytes, with settings saved at `settingsPath`.
    static func makeGenerator(settingsPath: String = settingsPath, wordListsPath: String = wordListsPath) -> Generator {
        CreateGeneratorKt.createGenerator(
            // @Sendable: the core calls this off the main thread, so it must not inherit main-actor isolation.
            readBundled: { @Sendable wordList in
                // The lists ship inside the app bundle, so a missing or unreadable file is a build error.
                // Crashlytics uploads fatalError messages, so every one in this file is a fixed string.
                guard let url = Bundle.main.url(forResource: wordList.fileName, withExtension: nil) else {
                    fatalError("A bundled Word List is missing from the app bundle")
                }
                do {
                    return try String(contentsOf: url, encoding: .utf8)
                } catch {
                    fatalError("Couldn't read a bundled Word List")
                }
            },
            settingsPath: settingsPath,
            wordListsPath: wordListsPath
        )
    }

    /// Application Support, not Documents: settings are app-private and never shown in Files.
    static var settingsPath: String {
        applicationSupport.appendingPathComponent("diceware.preferences_pb").path
    }

    /// App-private Custom Word Lists, kept on this device: excluded from iCloud and computer backups.
    static var wordListsPath: String { excludedFromBackup(applicationSupport.appendingPathComponent("wordlists")).path }

    /// Creates `directory` if needed and marks it, and so everything in it, as excluded from backup.
    static func excludedFromBackup(_ directory: URL) -> URL {
        var directory = directory
        // The app's own container is always writable; failing here means a broken install.
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try directory.setResourceValues(values)
        } catch {
            fatalError("Couldn't create a directory excluded from backup")
        }
        return directory
    }

    private static var applicationSupport: URL {
        // The app's own container always has Application Support; failing to create it means a broken install.
        do {
            return try FileManager.default.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
        } catch {
            fatalError("Couldn't open Application Support")
        }
    }
}
