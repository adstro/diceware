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
