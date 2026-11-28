import Foundation
import Testing
@testable import iosApp

@MainActor
struct AboutTests {
    private let text = AboutView.sections.map { String(localized: $0.body) }.joined(separator: "\n")

    @Test func explainsThatDicewareChoosesWordsByRollsOfDice() {
        #expect(text.contains("words chosen by rolls of dice"))
    }

    @Test func creditsTheEffWordListsUnderCcBy3() {
        #expect(text.contains("EFF Word Lists by the Electronic Frontier Foundation"))
        #expect(text.contains("CC BY 3.0"))
    }

    @Test func statesNoHistoryTheFirebaseReportsAndTheOnlyOtherNetworkUse() {
        #expect(text.contains("no history"))
        #expect(text.contains("crash reports and anonymous usage statistics to Google Firebase"))
        #expect(text.contains("never your passphrases"))
        #expect(text.contains("The only other time it uses the network is when you ask it to check eff.org"))
    }
}
