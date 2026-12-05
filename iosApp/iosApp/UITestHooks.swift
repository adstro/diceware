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
