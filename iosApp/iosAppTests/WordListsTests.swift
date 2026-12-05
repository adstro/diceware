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
struct WordListsTests {
    private static let temporary = FileManager.default.temporaryDirectory
    private let wordListsDirectory = DicewareApp.excludedFromBackup(temporary.appendingPathComponent(UUID().uuidString))
    /// Each test gets its own settings file and Word Lists, so nothing leaks between tests or into the app.
    private let generator: Generator

    init() {
        generator = DicewareApp.makeGenerator(
            settingsPath: Self.temporary.appendingPathComponent("\(UUID().uuidString).preferences_pb").path,
            wordListsPath: wordListsDirectory.path
        )
    }

    @Test func choosingEffShort1RerollsWithItsWordsAndFourDicePerWord() async throws {
        _ = try #require(await ready())

        generator.change(option: OptionChangeSetWordList(wordList: await loaded { !$0.isEmpty }[1].id))

        let ready = try #require(await ready { $0.strengthBits < 70 })
        let words = ready.passphrase.split(separator: " ").map(String.init)
        #expect(words.count == 6)
        #expect(words.allSatisfy(try wordsIn("eff_short_wordlist_1.txt").contains))
        // 6 Words × 4 dice × log₂6 ≈ 62.04 bits.
        #expect(abs(ready.strengthBits - 62.04) < 0.01)
    }

    @Test func wordListsShowEachEffWordListWithItsWordCountAndStrengthPerWord() async {
        let rows = await loaded { !$0.isEmpty }
            .map { "\(WordListsView.name(of: $0)): \(WordListsView.details(of: $0))" }

        #expect(rows == [
            "EFF Large: 7,776 Words · 12.9 bits per Word",
            "EFF Short #1: 1,296 Words · 10.3 bits per Word",
            "EFF Short #2: 1,296 Words · 10.3 bits per Word"
        ])
    }

    @Test func aPickedFileIsImportedNamedAfterItAndCanBeRenamedAndDeleted() async throws {
        let file = Self.temporary.appendingPathComponent("Animals.txt")
        try (0..<1296).map { "animal\($0)" }.joined(separator: "\n").write(to: file, atomically: true, encoding: .utf8)
        _ = await loaded { !$0.isEmpty }

        await DicewareApp.importFile(at: file, into: generator.library)

        let imported = try #require(await loaded { $0.count == 4 }.last)
        #expect("\(WordListsView.name(of: imported)): \(WordListsView.details(of: imported))"
            == "Animals: 1,296 Words · 10.3 bits per Word")
        let id = try #require(imported.id as? CustomWordListId)

        generator.library.rename(id: id, name: "Beasts")
        #expect(await loaded { $0.last?.name == "Beasts" }.count == 4)

        generator.library.delete(id: id)
        #expect(await loaded { $0.count == 3 }.count == 3)
    }

    @Test func anInvalidFileIsRejectedNamingTheLine() async throws {
        let file = Self.temporary.appendingPathComponent("bad.txt")
        try (0..<1296).map { $0 == 7 ? "ice cream" : "w\($0)" }.joined(separator: "\n")
            .write(to: file, atomically: true, encoding: .utf8)

        await DicewareApp.importFile(at: file, into: generator.library)

        let failed = try #require(generator.library.importState.value as? ImportStateFailed)
        #expect(WordListsView.message(for: failed.error) == "Not imported, line 8: the Word contains a space.")
    }

    @Test func anEffUpdateIsSummarizedAsWordsAddedAndRemovedWithASample() {
        let change = EffWordListChange(
            wordList: .short1, wordsAdded: 7, wordsRemoved: 2,
            sampleAdded: ["kiwi", "lime", "fig", "date", "plum"], sampleRemoved: ["acid", "zoom"]
        )

        #expect(WordListsView.summary(of: change) == [
            "EFF Short #1: 7 Words added, 2 removed",
            "Added: kiwi, lime, fig, date, plum, …",
            "Removed: acid, zoom"
        ])
    }

    @Test func anUpdatedEffWordListIsMarked() {
        let info = WordListInfo(
            id: EffWordList.large.toKotlinEnum(),
            name: nil,
            wordCount: 7776,
            strengthPerWordBits: 12.92,
            updated: true
        )

        #expect(WordListsView.details(of: info) == "7,776 Words · 12.9 bits per Word · Updated from eff.org")
    }

    @Test func aFailedEffCheckSaysWhyAndThatNothingChanged() {
        #expect(WordListsView.message(for: EffUpdateErrorRedirected.shared)
            == "eff.org redirected the download to another site, so it was refused. Nothing was changed.")
        #expect(WordListsView.message(
            for: EffUpdateErrorInvalid(
                wordList: .short2,
                error: ImportErrorBadLine(line: 8, problem: .wordHasWhitespace)
            )
        ) == "EFF Short #2 from eff.org is not a valid Word List. "
            + "Not imported, line 8: the Word contains a space. Nothing was changed.")
    }

    @Test func aChangeThatCouldNotBeSavedSaysNothingWasChanged() {
        #expect(WordListsView.changeFailedMessage
            == "There is not enough storage space to save the change. Nothing was changed.")
    }

    @Test func importingAnEffWordListOrSkippingARollSaysSo() {
        #expect(WordListsView.message(for: ImportErrorAlreadyImportedAsEff(wordList: .large))
            == "Not imported: already imported as EFF Large.")
        #expect(WordListsView.message(for: ImportErrorRollNotFound(roll: "1122"))
            == "Not imported: no line has the Roll 1122.")
    }

    @Test func everyRejectedImportSaysWhyNamingTheLine() {
        let messages: [(ImportError, String)] = [
            (ImportErrorWrongWordCount(wordCount: 1000), "Not imported: the file has 1,000 Words, but a Word List "
                + "needs exactly 6ⁿ Words (1,296, 7,776, 46,656, …)."),
            (ImportErrorDuplicateWord(line: 9, word: "Kiwi", firstLine: 2), "Not imported: line 9, “Kiwi”, repeats "
                + "the Word on line 2 (ignoring case)."),
            (ImportErrorRepeatedRoll(line: 5, firstLine: 1), "Not imported, line 5: the Roll repeats the Roll on "
                + "line 1."),
            (ImportErrorAlreadyImported(name: "Animals"), "Not imported: already imported as Animals."),
            (ImportErrorUnreadable.shared, "Not imported: the file could not be read."),
            (ImportErrorStorageFailed.shared, "Not imported: there is not enough storage space. Nothing was saved."),
            (ImportErrorBadLine(line: 3, problem: .invalidRoll), "Not imported, line 3: the Roll must be digits "
                + "1 to 6."),
            (ImportErrorBadLine(line: 3, problem: .mixedRollLength), "Not imported, line 3: the Roll has a different "
                + "number of dice from line 1."),
            (ImportErrorBadLine(line: 3, problem: .missingRoll), "Not imported, line 3: there is no Roll."),
            (ImportErrorBadLine(line: 3, problem: .lineTooLong), "Not imported: line 3 is too long to be a Word."),
            (ImportErrorBadLine(line: 3, problem: .notText), "Not imported: line 3 is not UTF-8 text.")
        ]

        for (error, message) in messages { #expect(WordListsView.message(for: error) == message) }
    }

    @Test func everyFailedEffCheckSaysWhyAndThatNothingChanged() {
        let messages: [(EffUpdateError, String)] = [
            (EffUpdateErrorOffline.shared, "Couldn’t reach eff.org. Check your connection and try again. "
                + "Nothing was changed."),
            (EffUpdateErrorHttpStatus(code: 503), "eff.org answered with error 503. Nothing was changed."),
            (EffUpdateErrorTooLarge.shared, "The download from eff.org was over 1 MB, so it was refused. "
                + "Nothing was changed."),
            (EffUpdateErrorStorageFailed.shared, "There is not enough storage space for the update. "
                + "Nothing was changed.")
        ]

        for (error, message) in messages { #expect(WordListsView.message(for: error) == message) }
    }

    @Test func anEffUpdateThatOnlyReordersWordsSaysSo() {
        let change = EffWordListChange(
            wordList: .large, wordsAdded: 0, wordsRemoved: 0, sampleAdded: [], sampleRemoved: []
        )

        #expect(WordListsView.summary(of: change) == ["EFF Large: the same Words, matched to different Rolls"])
    }

    @Test func customWordListsAreExcludedFromBackup() throws {
        let values = try wordListsDirectory.resourceValues(forKeys: [.isExcludedFromBackupKey])
        #expect(values.isExcludedFromBackup == true)
        #expect(try URL(fileURLWithPath: DicewareApp.wordListsPath)
            .resourceValues(forKeys: [.isExcludedFromBackupKey])
            .isExcludedFromBackup == true)
    }

    /// The first Word Lists state matching `until`.
    private func loaded(until: ([WordListInfo]) -> Bool) async -> [WordListInfo] {
        for await lists in generator.library.wordLists where until(lists) { return lists }
        return []
    }

    /// Waits out the first read of saved settings, then returns the first Ready state matching `until`.
    private func ready(until: (GeneratorStateReady) -> Bool = { _ in true }) async -> GeneratorStateReady? {
        for await state in generator.state {
            switch onEnum(of: state) {
            case .loading: continue
            case .ready(let ready): if until(ready) { return ready }
            case .awaitingDice, .randomnessUnavailable: return nil
            }
        }
        return nil
    }

    private func wordsIn(_ fileName: String) throws -> Set<String> {
        let url = try #require(Bundle.main.url(forResource: fileName, withExtension: nil))
        let lines = try String(contentsOf: url, encoding: .utf8).split(separator: "\n")
        return Set(lines.compactMap { $0.split(separator: "\t").last.map(String.init) })
    }
}
