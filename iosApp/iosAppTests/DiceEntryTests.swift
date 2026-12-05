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

import Foundation
import Shared
import SwiftUI
import Testing
@testable import iosApp

@MainActor
struct DiceEntryTests {
    /// Each test gets its own settings file, so saved settings never leak between tests or into the app.
    private let generator = DicewareApp.makeGenerator(
        settingsPath: FileManager.default.temporaryDirectory
            .appendingPathComponent("\(UUID().uuidString).preferences_pb").path
    )

    @Test func diceModeBuildsThePassphraseFromEnteredDiceOneWordPerRoll() async throws {
        for await state in generator.state where !(state is GeneratorStateLoading) { break }

        generator.change(option: OptionChangeSetMode(mode: .dice))
        #expect(generator.state.value is GeneratorStateAwaitingDice)
        // EFF Large: 5 dice per Roll. 11111 is "abacus", 66666 is "zoom".
        #expect(DiceEntryView.prompt(for: generator.diceEntry.value) == "Word 1 of 6: roll 5 dice")
        for _ in 0..<5 { generator.enterDie(face: 1) }
        for _ in 0..<5 { generator.enterDie(face: 6) }
        #expect(generator.diceEntry.value.words == ["abacus", "zoom"])
        for _ in 0..<20 { generator.enterDie(face: 1) }

        let ready = try #require(generator.state.value as? GeneratorStateReady)
        #expect(ready.passphrase == "abacus zoom abacus abacus abacus abacus")
    }

    @Test func aDigitAndASymbolAreEachRolledWithTwoDiceAfterTheWords() async throws {
        for await state in generator.state where !(state is GeneratorStateLoading) { break }
        generator.change(option: OptionChangeSetMode(mode: .dice))
        generator.change(option: OptionChangeSetAppendDigit(on: true))
        generator.change(option: OptionChangeSetAppendSymbol(on: true))
        generator.startDiceEntry()

        for _ in 0..<30 { generator.enterDie(face: 1) }
        #expect(DiceEntryView.prompt(for: generator.diceEntry.value) == "Digit: roll 2 dice")
        // 6 6 is one of the six two-dice outcomes that would favor some digits, so it is rolled again.
        generator.enterDie(face: 6)
        generator.enterDie(face: 6)
        #expect(generator.diceEntry.value.rerollDigit)
        #expect(DiceEntryView.prompt(for: generator.diceEntry.value) == "Digit: roll 2 dice")
        generator.enterDie(face: 1)
        generator.enterDie(face: 1)
        #expect(DiceEntryView.prompt(for: generator.diceEntry.value) == "Symbol: roll 2 dice")
        generator.enterDie(face: 1)
        generator.enterDie(face: 1)

        #expect(DiceEntryView.prompt(for: generator.diceEntry.value) == "Every Roll is entered.")
        let ready = try #require(generator.state.value as? GeneratorStateReady)
        #expect(ready.passphrase == "abacus abacus abacus abacus abacus abacus0!")
    }

    @Test func dieButtonsAreLabeledForVoiceOver() {
        #expect((1...6).map(DiceEntryView.label(face:)) == (1...6).map { "Die face \($0)" })
    }

    @Test func theDiceEntrySheetIsCoveredWhenTheSceneIsNotActiveOrTheScreenIsCaptured() {
        // The root view's cover does not reach a sheet, so the sheet carries its own.
        let sheet = GeneratorView.diceEntrySheet(generator: generator)

        #expect(type(of: sheet.modifier) == PrivacyCover.self)
        #expect(PrivacyCover.isShown(in: .inactive, captured: false))
        #expect(PrivacyCover.isShown(in: .background, captured: false))
        #expect(PrivacyCover.isShown(in: .active, captured: true))
    }
}
