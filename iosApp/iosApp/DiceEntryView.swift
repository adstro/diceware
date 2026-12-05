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

import Shared
import SwiftUI

/// Renders the core's Dice entry state and forwards each die to the core.
struct DiceEntryView: View {
    let generator: Generator
    @State private var entry: DiceEntryState?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                if let entry { content(entry) }
            }
            .navigationTitle("Enter dice")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
        .task {
            for await newEntry in generator.diceEntry { entry = newEntry }
        }
    }

    private func content(_ entry: DiceEntryState) -> some View {
        VStack(spacing: 16) {
            Text(Self.prompt(for: entry)).font(.headline)
            if entry.rerollDigit {
                Text("That Roll doesn't pick a digit. Roll the 2 dice again.").foregroundStyle(.red)
            }
            if entry.step != .done {
                Text(
                    (0..<Int(entry.diceInRoll))
                        .map { $0 < entry.roll.count ? "\(entry.roll[$0])" : "–" }
                        .joined(separator: " ")
                )
                    .font(.system(.title, design: .monospaced))
                    .accessibilityLabel("Dice entered: \(entry.roll.map { "\($0)" }.joined(separator: ", "))")
                // Columns share the width, so the buttons grow with the text instead of overlapping.
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                    ForEach(1...6, id: \.self) { face in
                        Button { generator.enterDie(face: Int32(face)) } label: {
                            Text("\(face)").font(.title).frame(maxWidth: .infinity, minHeight: 64)
                        }
                        .buttonStyle(.bordered)
                        .accessibilityLabel(Self.label(face: face))
                    }
                }
            }
            Button("Remove last die") { generator.removeLastDie() }
                .disabled(entry.words.isEmpty && entry.roll.isEmpty)
            // Below the keypad, so the dice stay in reach as Words pile up.
            ForEach(Array(entry.words.enumerated()), id: \.offset) { _, word in
                Text(word).font(.system(.title3, design: .monospaced))
            }
        }
        .padding(24)
        .frame(maxWidth: 600)
    }

    static func label(face: Int) -> String { String(localized: "Die face \(face)") }

    static func prompt(for entry: DiceEntryState) -> String {
        switch entry.step {
        case .word:
            String(localized: "Word \(entry.words.count + 1) of \(entry.wordCount): roll \(entry.diceInRoll) dice")
        case .digit: String(localized: "Digit: roll 2 dice")
        case .symbol: String(localized: "Symbol: roll 2 dice")
        case .done: String(localized: "Every Roll is entered.")
        }
    }
}
