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

/// Renders the core's Generator state; all logic lives in the shared core.
struct GeneratorView: View {
    let generator: Generator
    @State private var state: GeneratorState?
    @State private var options: PassphraseOptions?
    @State private var wordLists: [WordListInfo] = []
    @Binding var showingWordLists: Bool
    @State private var showingAbout = false
    @State private var showingDiceEntry = false
    @State private var copyConfirmation: UUID?
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        NavigationStack {
            // Scroll only when Dynamic Type makes the content taller than the screen.
            ViewThatFits(in: .vertical) {
                content
                ScrollView { content }
            }
            .navigationTitle("Diceware")
            .toolbar {
                Menu {
                    Button("Word Lists") { showingWordLists = true }
                    Button("About") { showingAbout = true }
                } label: {
                    Label("More options", systemImage: "ellipsis.circle")
                }
            }
            .navigationDestination(isPresented: $showingWordLists) { WordListsView(generator: generator) }
            .navigationDestination(isPresented: $showingAbout) { AboutView() }
            .sheet(isPresented: $showingDiceEntry) { Self.diceEntrySheet(generator: generator) }
        }
        .task {
            for await newState in generator.state { state = newState }
        }
        .task {
            for await newOptions in generator.options { options = newOptions }
        }
        .task {
            for await newWordLists in generator.library.wordLists { wordLists = newWordLists }
        }
    }

    @ViewBuilder private var content: some View {
        if let state {
            if Self.sideBySide(
                horizontal: horizontalSizeClass,
                vertical: verticalSizeClass,
                dynamicTypeSize: dynamicTypeSize
            ) {
                HStack(spacing: 32) {
                    VStack(spacing: 24) { passphrasePane(state) }
                        .frame(maxWidth: .infinity)
                    optionsPane(state)
                        .frame(maxWidth: .infinity)
                }
                .padding(24)
                .frame(maxWidth: 1000)
            } else {
                VStack(spacing: 24) {
                    passphrasePane(state)
                    optionsPane(state)
                }
                .padding(24)
                .frame(maxWidth: 600)
            }
        }
    }

    /// Passphrase and options side by side on a wide window (iPad, or any regular width) and in a short one
    /// (iPhone landscape); one above the other otherwise, and always at accessibility text sizes, where half the
    /// width breaks Words and labels mid-word.
    static func sideBySide(
        horizontal: UserInterfaceSizeClass?,
        vertical: UserInterfaceSizeClass?,
        dynamicTypeSize: DynamicTypeSize
    ) -> Bool {
        !dynamicTypeSize.isAccessibilitySize && (horizontal == .regular || vertical == .compact)
    }

    @ViewBuilder private func passphrasePane(_ state: GeneratorState) -> some View {
        switch onEnum(of: state) {
        // Saved settings arrive within milliseconds; showing controls before then would let them be overwritten.
        case .loading:
            EmptyView()
        case .ready(let ready):
            PassphraseView(ready: ready)
            Text("Strength: \(ready.strengthBits, specifier: "%.1f") bits")
            if ready.isWeak {
                Text("Weak: below 64 bits. Add Words for a stronger passphrase.")
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
        case .awaitingDice:
            Text("Roll your dice and enter each Roll to build a passphrase.")
                .multilineTextAlignment(.center)
        case .randomnessUnavailable:
            Text("Secure randomness is unavailable on this device, so no passphrase was generated.")
                .foregroundStyle(.red)
                .multilineTextAlignment(.center)
        }
        if options?.mode == .dice {
            Button("Enter dice") {
                generator.startDiceEntry()
                showingDiceEntry = true
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(buttonShape)
        } else {
            Button("Roll new passphrase") { generator.regenerate() }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(buttonShape)
        }
        if case .ready(let ready) = onEnum(of: state) {
            Button("Copy") { copy(ready.passphrase) }
                .buttonStyle(.bordered)
                .buttonBorderShape(buttonShape)
            if let copyConfirmation {
                Text(PassphraseClipboard.confirmation)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    // A new copy restarts the timer.
                    .task(id: copyConfirmation) {
                        guard (try? await Task.sleep(for: .seconds(4))) != nil else { return }
                        self.copyConfirmation = nil
                    }
            }
        }
    }

    private func copy(_ passphrase: String) {
        PassphraseClipboard.copy(passphrase)
        copyConfirmation = UUID()
        UIAccessibility.post(notification: .announcement, argument: PassphraseClipboard.confirmation)
    }

    /// A capsule's round ends clip a label that wraps at accessibility text sizes.
    private var buttonShape: ButtonBorderShape {
        dynamicTypeSize.isAccessibilitySize ? .roundedRectangle : .automatic
    }

    @ViewBuilder private func optionsPane(_ state: GeneratorState) -> some View {
        if let options, !(state is GeneratorStateLoading) {
            OptionsControls(generator: generator, options: options, wordLists: wordLists)
        }
    }

    /// The root view's privacy cover does not reach a sheet, so the Dice entry sheet carries its own.
    static func diceEntrySheet(generator: Generator) -> ModifiedContent<DiceEntryView, PrivacyCover> {
        DiceEntryView(generator: generator).modifier(PrivacyCover())
    }
}

/// The Passphrase as one line of text to the eye, but to VoiceOver one element per Word (then per appended
/// character), each with a "Spell out" action that reads the whole Passphrase character by character.
struct PassphraseView: View {
    let ready: GeneratorStateReady

    var body: some View {
        Text(ready.passphrase)
            // Monospaced keeps l, 1 and I distinguishable.
            .font(.system(.title, design: .monospaced))
            .multilineTextAlignment(.center)
            .accessibilityRepresentation {
                HStack {
                    ForEach(Array(ready.parts.enumerated()), id: \.offset) { _, part in
                        Text(part.spoken)
                            .accessibilityAction(named: "Spell out") {
                                UIAccessibility.post(
                                    notification: .announcement,
                                    argument: Self.spelledOut(ready.passphrase)
                                )
                            }
                            .accessibilityIdentifier("passphrasePart")
                    }
                }
            }
    }

    /// The Passphrase for VoiceOver to read one character at a time, naming capitals and punctuation.
    static func spelledOut(_ passphrase: String) -> NSAttributedString {
        NSAttributedString(string: passphrase, attributes: [.accessibilitySpeechSpellOut: true])
    }
}

/// Renders the core's PassphraseOptions, with every Word List to pick from, and forwards each change to the core.
struct OptionsControls: View {
    let generator: Generator
    let options: PassphraseOptions
    let wordLists: [WordListInfo]
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let range = PassphraseOptions.companion.WORD_COUNTS
        VStack(spacing: 12) {
            let modePicker = Picker(
                "Mode",
                selection: Binding(
                    get: { options.mode },
                    set: { generator.change(option: OptionChangeSetMode(mode: $0)) }
                )
            ) {
                Text("Random").tag(Mode.random)
                Text("Dice").tag(Mode.dice)
            }
            // A segmented control's text stops growing with Dynamic Type, so large text gets a menu instead.
            if dynamicTypeSize.isAccessibilitySize {
                LabeledContent("Mode") { modePicker.pickerStyle(.menu) }
            } else {
                modePicker.pickerStyle(.segmented)
            }
            LabeledContent("Word List") {
                Picker(
                    "Word List",
                    // Word List ids are Kotlin objects behind a protocol, so the Picker selects by position.
                    selection: Binding(
                        get: { wordLists.firstIndex { ($0.id as AnyObject).isEqual(options.wordList) } ?? 0 },
                        set: { generator.change(option: OptionChangeSetWordList(wordList: wordLists[$0].id)) }
                    )
                ) {
                    ForEach(wordLists.indices, id: \.self) { Text(WordListsView.name(of: wordLists[$0])).tag($0) }
                }
            }
            LabeledContent("Words: \(options.wordCount)") {
                Stepper(
                    "Words: \(options.wordCount)",
                    value: Binding(
                        get: { Int(options.wordCount) },
                        set: { generator.change(option: OptionChangeSetWordCount(count: Int32($0))) }
                    ),
                    in: Int(range.first)...Int(range.last)
                )
                .labelsHidden()
            }
            LabeledContent("Separator") {
                Picker(
                    "Separator",
                    selection: Binding(
                        get: { options.separator },
                        set: { generator.change(option: OptionChangeSetSeparator(separator: $0)) }
                    )
                ) {
                    ForEach(Separator.allCases, id: \.self) { Text(Self.label(of: $0)).tag($0) }
                }
            }
            Toggle(
                "Capitalize each Word",
                isOn: Binding(
                    get: { options.capitalize },
                    set: { generator.change(option: OptionChangeSetCapitalize(on: $0)) }
                )
            )
            Toggle(
                "Add a digit",
                isOn: Binding(
                    get: { options.appendDigit },
                    set: { generator.change(option: OptionChangeSetAppendDigit(on: $0)) }
                )
            )
            Toggle(
                "Add a symbol",
                isOn: Binding(
                    get: { options.appendSymbol },
                    set: { generator.change(option: OptionChangeSetAppendSymbol(on: $0)) }
                )
            )
        }
        .labeledContentStyle(StackedAtAccessibilitySizes())
    }

    private static func label(of separator: Separator) -> LocalizedStringKey {
        switch separator {
        case .space: "Space"
        case .hyphen: "Hyphen"
        case .period: "Period"
        case .underscore: "Underscore"
        case .none: "None"
        }
    }
}

/// Label and value on one line, or the value under its label at accessibility text sizes, where sharing the line
/// would break both mid-word.
struct StackedAtAccessibilitySizes: LabeledContentStyle {
    func makeBody(configuration: Configuration) -> some View { Row(configuration: configuration) }

    private struct Row: View {
        let configuration: Configuration
        @Environment(\.dynamicTypeSize) private var dynamicTypeSize

        var body: some View {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading) {
                    configuration.label
                    configuration.content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack {
                    configuration.label
                    Spacer()
                    configuration.content
                }
            }
        }
    }
}
