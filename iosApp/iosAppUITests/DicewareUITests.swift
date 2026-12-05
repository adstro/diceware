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

import UIKit
import XCTest

/// Drives the real app through what a user does. Every launch starts from default settings and no Custom Word
/// Lists unless a test relaunches on purpose; nothing here uses the network.
@MainActor
final class DicewareUITests: XCTestCase {
    private let app = XCUIApplication()
    private let timeout: TimeInterval = 10

    // MARK: Random generation and options

    func testOpensWithASixWordEffLargePassphraseAndRollsANewOne() {
        launch()

        XCTAssertEqual(words().count, 6)
        XCTAssertTrue(text("Strength: 77.5 bits").exists)
        let first = words()

        app.buttons["Roll new passphrase"].tap()

        // Same 6 Words twice in a row: 1 in 7776⁶.
        XCTAssertTrue(waitUntil { self.words() != first })
        XCTAssertEqual(words().count, 6)
    }

    func testWordCountAndWordListSetTheWordsAndTheStrength() {
        launch()

        app.steppers.firstMatch.buttons["Increment"].tap()
        XCTAssertTrue(text("Strength: 90.5 bits").waitForExistence(timeout: timeout))
        XCTAssertEqual(words().count, 7)

        for _ in 0..<4 { app.steppers.firstMatch.buttons["Decrement"].tap() }
        XCTAssertTrue(text("Strength: 38.8 bits").waitForExistence(timeout: timeout))
        XCTAssertEqual(words().count, 3)
        XCTAssertTrue(text("Weak: below 64 bits. Add Words for a stronger passphrase.").exists)

        for _ in 0..<3 { app.steppers.firstMatch.buttons["Increment"].tap() }
        choose("EFF Short #1", in: "Word List")
        // 6 Words × 4 dice × log₂6.
        XCTAssertTrue(text("Strength: 62.0 bits").waitForExistence(timeout: timeout))
        XCTAssertEqual(words().count, 6)
    }

    func testCapitalizeDigitAndSymbolShapeThePassphrase() {
        launch()

        toggle("Capitalize each Word")
        toggle("Add a digit")
        toggle("Add a symbol")

        // Six Words, then the digit and the symbol, each its own part.
        XCTAssertTrue(waitUntil { self.words().count == 8 })
        let parts = words()
        XCTAssertTrue(parts.prefix(6).allSatisfy { $0.first?.isUppercase == true }, "\(parts)")
        XCTAssertTrue(parts[6].wholeMatch(of: /[0-9]/) != nil, parts[6])
        XCTAssertTrue(parts[7].wholeMatch(of: /[!@#$%&*\-_+=?]/) != nil, parts[7])
    }

    func testCopyPutsThePassphraseWithItsSeparatorOnTheClipboardAndSaysSo() async {
        launch()
        choose("Hyphen", in: "Separator")
        XCTAssertTrue(waitUntil { self.words().count == 6 })

        app.buttons["Copy"].tap()

        XCTAssertTrue(text("Copied. Clears from the clipboard in 60 seconds.").waitForExistence(timeout: timeout))
        // Reading another app's copy can block on the system's paste prompt, so read off the main thread and allow
        // it when it shows; some simulators (GitHub's runner) never show it.
        let pasted = Task.detached { UIPasteboard.general.string }
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow Paste"]
        if allow.waitForExistence(timeout: 5) { allow.tap() }
        let clipboard = await pasted.value
        XCTAssertEqual(clipboard, words().joined(separator: "-"))
    }

    // MARK: Dice Mode

    func testDiceModeBuildsThePassphraseFromTheEnteredDice() {
        launch()
        app.buttons["Dice"].tap()
        let prompt = text("Roll your dice and enter each Roll to build a passphrase.")
        XCTAssertTrue(prompt.waitForExistence(timeout: timeout))

        app.buttons["Enter dice"].tap()
        XCTAssertTrue(text("Word 1 of 6: roll 5 dice").waitForExistence(timeout: timeout))
        enter(die: 6, times: 4)
        XCTAssertTrue(app.staticTexts["Dice entered: 6, 6, 6, 6"].exists)
        app.buttons["Remove last die"].tap()
        XCTAssertTrue(app.staticTexts["Dice entered: 6, 6, 6"].waitForExistence(timeout: timeout))
        enter(die: 6, times: 2)
        // EFF Large: 66666 is "zoom", 11111 is "abacus".
        XCTAssertTrue(text("zoom").waitForExistence(timeout: timeout))
        XCTAssertTrue(text("Word 2 of 6: roll 5 dice").exists)

        enter(die: 1, times: 25)
        XCTAssertTrue(text("Every Roll is entered.").waitForExistence(timeout: timeout))
        app.buttons["Done"].tap()

        XCTAssertTrue(waitUntil { self.words() == ["zoom", "abacus", "abacus", "abacus", "abacus", "abacus"] })
        XCTAssertTrue(text("Strength: 77.5 bits").exists)
    }

    // MARK: Word Lists

    func testAnOpenedWordListIsImportedRenamedAndDeletedFallingBackToEffLarge() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("Animals.txt")
        try (0..<1296).map { "animal\($0)" }.joined(separator: "\n").write(to: file, atomically: true, encoding: .utf8)
        launch(environment: ["DICEWARE_OPEN_FILE": file.path])

        // "Open in…" shows the Word Lists, then the import's result.
        let imported = app.alerts["Imported Animals."]
        XCTAssertTrue(imported.waitForExistence(timeout: timeout))
        imported.buttons["OK"].tap()
        XCTAssertTrue(row("Animals").exists)
        XCTAssertTrue(row("EFF Large").exists)
        app.navigationBars.buttons["Diceware"].tap()

        choose("Animals", in: "Word List")
        XCTAssertTrue(waitUntil { self.words().allSatisfy { $0.hasPrefix("animal") } })
        XCTAssertTrue(text("Strength: 62.0 bits").exists)

        openMenuItem("Word Lists")
        reveal("Rename", in: row("Animals"))
        app.buttons["Rename"].tap()
        let name = app.alerts["Rename Word List"].textFields.firstMatch
        name.tap()
        name.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "Animals".count) + "Beasts")
        app.alerts["Rename Word List"].buttons["Rename"].tap()
        XCTAssertTrue(row("Beasts").waitForExistence(timeout: timeout))

        reveal("Delete", in: row("Beasts"))
        app.buttons["Delete"].tap()
        app.sheets.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(waitUntil { !self.row("Beasts").exists })

        app.navigationBars.buttons["Diceware"].tap()
        XCTAssertTrue(text("Strength: 77.5 bits").waitForExistence(timeout: timeout))
        XCTAssertTrue(picker("Word List").label.hasSuffix("EFF Large"))
        XCTAssertFalse(words().contains { $0.hasPrefix("animal") })
    }

    func testACustomWordListCanBeRenamedFromItsLongPressMenu() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("Birds.txt")
        try (0..<1296).map { "bird\($0)" }.joined(separator: "\n").write(to: file, atomically: true, encoding: .utf8)
        launch(environment: ["DICEWARE_OPEN_FILE": file.path])
        let imported = app.alerts["Imported Birds."]
        XCTAssertTrue(imported.waitForExistence(timeout: timeout))
        imported.buttons["OK"].tap()

        row("Birds").press(forDuration: 1.5)
        XCTAssertTrue(app.buttons["Rename"].waitForExistence(timeout: timeout))
        app.buttons["Rename"].tap()
        let name = app.alerts["Rename Word List"].textFields.firstMatch
        XCTAssertTrue(name.waitForExistence(timeout: timeout))
        name.tap()
        name.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "Birds".count) + "Owls")
        app.alerts["Rename Word List"].buttons["Rename"].tap()
        XCTAssertTrue(row("Owls").waitForExistence(timeout: timeout))
        XCTAssertFalse(row("Birds").exists)
    }

    func testEffWordListsOfferAnUpdateCheckAndNothingToRestore() {
        launch()
        openMenuItem("Word Lists")

        XCTAssertTrue(row("EFF Large").waitForExistence(timeout: timeout))
        XCTAssertTrue(row("EFF Short #1").exists)
        XCTAssertTrue(row("EFF Short #2").exists)
        XCTAssertTrue(app.buttons["Check for updates"].isEnabled)
        // Restoring is offered only once an EFF Word List was updated from eff.org.
        XCTAssertFalse(app.buttons["Restore bundled lists"].isEnabled)
        XCTAssertTrue(app.buttons["Import"].isEnabled)
    }

    // MARK: About

    func testAboutExplainsDicewareCreditsTheEffAndStatesThePrivacyGuarantees() {
        launch()
        openMenuItem("About")

        for header in ["What is Diceware?", "Word lists", "Privacy"] {
            XCTAssertTrue(text(header).waitForExistence(timeout: timeout), header)
        }
        XCTAssertTrue(text(containing: "CC BY 3.0").exists)
        XCTAssertTrue(text(containing: "keeps no history of your passphrases").exists)
    }

    // MARK: Persistence and accessibility

    func testLandscapePutsTheOptionsBesideThePassphrase() {
        launch()
        XCUIDevice.shared.orientation = .landscapeLeft
        defer { XCUIDevice.shared.orientation = .portrait }

        let roll = app.buttons["Roll new passphrase"]
        let wordList = picker("Word List")
        XCTAssertTrue(roll.waitForExistence(timeout: timeout))
        XCTAssertTrue(waitUntil { wordList.exists && wordList.frame.minX > roll.frame.maxX })
        XCTAssertEqual(words().count, 6)
    }

    func testSettingsSurviveARelaunch() {
        launch()
        app.steppers.firstMatch.buttons["Increment"].tap()
        choose("EFF Short #2", in: "Word List")
        toggle("Capitalize each Word")
        XCTAssertTrue(waitUntil {
            self.words().count == 7 && self.words().allSatisfy { $0.first?.isUppercase == true }
        })

        app.terminate()
        launch(reset: false)

        // 7 Words × 4 dice × log₂6.
        XCTAssertTrue(text("Strength: 72.4 bits").waitForExistence(timeout: timeout))
        XCTAssertEqual(words().count, 7)
        XCTAssertTrue(words().allSatisfy { $0.first?.isUppercase == true })
        XCTAssertEqual(app.switches["Capitalize each Word"].value as? String, "1")
    }

    func testEveryControlCanBeReachedAndTappedAtTheLargestAccessibilityTextSize() {
        launch(arguments: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])

        // At accessibility sizes the mode is a menu instead of a segmented control.
        for control in [
            app.buttons["Roll new passphrase"], app.buttons["Copy"], picker("Mode"), picker("Word List"),
            app.steppers.firstMatch.buttons["Increment"], picker("Separator"),
            app.switches["Capitalize each Word"], app.switches["Add a digit"], app.switches["Add a symbol"]
        ] {
            XCTAssertTrue(scrollToHittable(control), control.debugDescription)
        }
        app.switches["Add a symbol"].switches.firstMatch.tap()
        XCTAssertEqual(app.switches["Add a symbol"].value as? String, "1")
        // The Passphrase is scrolled off screen by now, where XCUITest may not list it.
        for _ in 0..<5 where words().isEmpty { app.swipeDown() }
        XCTAssertTrue(waitUntil { self.words().count == 7 })
    }

    // MARK: Helpers

    private func launch(reset: Bool = true, arguments: [String] = [], environment: [String: String] = [:]) {
        continueAfterFailure = false
        app.launchArguments = (reset ? ["-resetForUITests"] : []) + arguments
        app.launchEnvironment = environment
        app.launch()
    }

    /// The Passphrase's parts in order: each Word, then any digit and symbol.
    private func words() -> [String] {
        app.staticTexts.matching(identifier: "passphrasePart").allElementsBoundByIndex.map(\.label)
    }

    private func text(_ label: String) -> XCUIElement { app.staticTexts[label] }

    private func text(containing fragment: String) -> XCUIElement {
        app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", fragment)).firstMatch
    }

    private func row(_ name: String) -> XCUIElement {
        app.cells.containing(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }

    private func toggle(_ label: String) {
        let row = app.switches[label]
        XCTAssertTrue(scrollToHittable(row), label)
        let before = row.value as? String
        row.switches.firstMatch.tap()
        XCTAssertTrue(waitUntil { row.value as? String != before }, label)
    }

    private func choose(_ option: String, in picker: String) {
        let menu = self.picker(picker)
        XCTAssertTrue(scrollToHittable(menu), picker)
        menu.tap()
        app.buttons[option].firstMatch.tap()
        XCTAssertTrue(waitUntil { menu.label.hasSuffix(option) }, "\(picker): \(option)")
    }

    /// A menu picker, whose label ends with the chosen option.
    private func picker(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", label + ",")).firstMatch
    }

    private func openMenuItem(_ item: String) {
        app.buttons["More options"].tap()
        app.buttons[item].tap()
    }

    private func enter(die face: Int, times: Int) {
        for _ in 0..<times { app.buttons["Die face \(face)"].tap() }
    }

    private func scrollToHittable(_ element: XCUIElement) -> Bool {
        guard element.waitForExistence(timeout: timeout) else { return false }
        for _ in 0..<5 where !element.isHittable { app.swipeUp() }
        return element.isHittable
    }

    /// Swipes [row] left until its swipe action [action] shows; a slow simulator can miss the first swipe.
    private func reveal(_ action: String, in row: XCUIElement) {
        XCTAssertTrue(row.waitForExistence(timeout: timeout))
        for _ in 0..<3 where !app.buttons[action].exists {
            row.swipeLeft()
            _ = app.buttons[action].waitForExistence(timeout: 2)
        }
        XCTAssertTrue(app.buttons[action].exists, action)
    }

    private func waitUntil(_ condition: @escaping () -> Bool) -> Bool {
        let predicate = NSPredicate { _, _ in MainActor.assumeIsolated(condition) }
        return XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: nil)], timeout: timeout)
            == .completed
    }
}
