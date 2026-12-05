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

#if DEBUG
import Foundation

/// Launch options for the UI tests, compiled only into debug builds so Release never reads them.
@MainActor
enum UITestHooks {
    /// `-resetForUITests`: start with default settings and no Custom Word Lists.
    static func resetIfAsked() {
        guard ProcessInfo.processInfo.arguments.contains("-resetForUITests") else { return }
        try? FileManager.default.removeItem(atPath: DicewareApp.settingsPath)
        try? FileManager.default.removeItem(atPath: DicewareApp.wordListsPath)
    }

    /// `DICEWARE_OPEN_FILE=<path>`: opens that file at launch, as "Open in…" from another app does.
    static var fileToOpen: URL? {
        ProcessInfo.processInfo.environment["DICEWARE_OPEN_FILE"].map(URL.init(fileURLWithPath:))
    }
}
#endif
