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
import Testing
@testable import iosApp

@MainActor
struct GeneratorTests {
    /// Each test gets its own settings file, so saved settings never leak between tests or into the app.
    private let generator = DicewareApp.makeGenerator(
        settingsPath: FileManager.default.temporaryDirectory
            .appendingPathComponent("\(UUID().uuidString).preferences_pb").path
    )

    @Test func opensWithASixWordPassphraseFromTheEffLargeWordList() async throws {
        let words = try #require(await ready()).passphrase.split(separator: " ").map(String.init)

        #expect(words.count == 6)
        #expect(words.allSatisfy(try effLargeWords().contains))
    }

    @Test func regenerateRollsAFreshPassphrase() async throws {
        let first = try #require(await ready()).passphrase

        generator.regenerate()

        // Same 6 Words twice in a row: 1 in 7776⁶ (~2⁻⁷⁷).
        #expect(try #require(await ready()).passphrase != first)
    }

    @Test func fewerWordsLowerTheStrengthBelowTheWarning() async throws {
        #expect(try #require(await ready()).isWeak == false)

        generator.change(option: OptionChangeSetWordCount(count: 4))

        let ready = try #require(await ready())
        #expect(ready.passphrase.split(separator: " ").count == 4)
        // 4 Words × 5 dice × log₂6 ≈ 51.7 bits.
        #expect(abs(ready.strengthBits - 51.70) < 0.01)
        #expect(ready.isWeak)
    }

    @Test func separatorAndTogglesShapeThePassphrase() async throws {
        _ = try #require(await ready())

        generator.change(option: OptionChangeSetSeparator(separator: .hyphen))
        generator.change(option: OptionChangeSetCapitalize(on: true))
        generator.change(option: OptionChangeSetAppendDigit(on: true))
        generator.change(option: OptionChangeSetAppendSymbol(on: true))

        let passphrase = try #require(await ready()).passphrase
        #expect(passphrase.wholeMatch(of: /([A-Z][a-z-]*-){5}[A-Z][a-z-]*[0-9][!@#$%&*\-_+=?]/) != nil)
    }

    @Test func eachWordIsItsOwnVoiceOverElementAndSpellOutReadsEveryCharacter() {
        let ready = GeneratorStateReady(passphrase: "Ab-zoom7!", strengthBits: 20, words: ["Ab", "zoom"])

        #expect(ready.parts.map(\.spoken) == ["Ab", "zoom", "7", "!"])
        let spelled = PassphraseView.spelledOut(ready.passphrase)
        #expect(spelled.string == "Ab-zoom7!")
        #expect(spelled.attribute(.accessibilitySpeechSpellOut, at: 0, effectiveRange: nil) as? Bool == true)
    }

    @Test func passphraseAndOptionsSitSideBySideOnIPadAndInIPhoneLandscape() {
        // iPad, either orientation.
        #expect(GeneratorView.sideBySide(horizontal: .regular, vertical: .regular, dynamicTypeSize: .large))
        // iPhone landscape.
        #expect(GeneratorView.sideBySide(horizontal: .compact, vertical: .compact, dynamicTypeSize: .large))
        // iPhone portrait.
        #expect(!GeneratorView.sideBySide(horizontal: .compact, vertical: .regular, dynamicTypeSize: .large))
    }

    @Test func accessibilityTextSizesStackThePassphraseAboveTheOptionsEverywhere() {
        #expect(!GeneratorView.sideBySide(horizontal: .regular, vertical: .regular, dynamicTypeSize: .accessibility1))
        #expect(!GeneratorView.sideBySide(horizontal: .compact, vertical: .compact, dynamicTypeSize: .accessibility5))
    }

    /// Waits out the first read of saved settings, then returns the Ready state (nil if randomness failed).
    private func ready() async -> GeneratorStateReady? {
        for await state in generator.state {
            switch onEnum(of: state) {
            case .loading: continue
            case .ready(let ready): return ready
            case .awaitingDice, .randomnessUnavailable: return nil
            }
        }
        return nil
    }

    private func effLargeWords() throws -> Set<String> {
        let url = try #require(Bundle.main.url(forResource: "eff_large_wordlist", withExtension: "txt"))
        let lines = try String(contentsOf: url, encoding: .utf8).split(separator: "\n")
        return Set(lines.compactMap { $0.split(separator: "\t").last.map(String.init) })
    }
}
