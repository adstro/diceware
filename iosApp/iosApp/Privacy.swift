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

import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Copies a Passphrase so it never syncs over Universal Clipboard and is gone a minute later.
enum PassphraseClipboard {
    static let lifetime: TimeInterval = 60

    /// Shown and announced to VoiceOver after a copy.
    static var confirmation: String {
        String(localized: "Copied. Clears from the clipboard in \(Int(lifetime)) seconds.")
    }

    static func options(now: Date = .now) -> [UIPasteboard.OptionsKey: Any] {
        [.localOnly: true, .expirationDate: now.addingTimeInterval(lifetime)]
    }

    static func copy(_ passphrase: String, to pasteboard: UIPasteboard = .general, now: Date = .now) {
        pasteboard.setItems([[UTType.utf8PlainText.identifier: passphrase]], options: options(now: now))
    }
}

/// Hides the app behind a plain cover whenever the scene is not active, so the app switcher snapshot never shows a
/// Passphrase, and while the screen is recorded or mirrored (AirPlay included), like FLAG_SECURE on Android.
struct PrivacyCover: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @State private var captured = false

    // Inactive too: the app switcher shows the inactive scene before the background snapshot is taken.
    static func isShown(in phase: ScenePhase, captured: Bool) -> Bool { phase != .active || captured }

    func body(content: Content) -> some View {
        content
            .background { CaptureStateReader { captured = $0 } }
            .overlay {
                if Self.isShown(in: scenePhase, captured: captured) {
                    ZStack {
                        Color(uiColor: .systemBackground)
                        Text("Diceware").font(.largeTitle)
                    }
                    .ignoresSafeArea()
                }
            }
    }
}

/// Reports whether the scene's screen is being captured (recorded, mirrored or sent over AirPlay). SwiftUI has no
/// environment value for this, so a UIView reads the scene capture state trait.
struct CaptureStateReader: UIViewRepresentable {
    let onChange: (Bool) -> Void

    func makeUIView(context: Context) -> CaptureStateView { CaptureStateView(onChange: onChange) }

    func updateUIView(_ uiView: CaptureStateView, context: Context) { uiView.onChange = onChange }
}

final class CaptureStateView: UIView {
    var onChange: (Bool) -> Void

    init(onChange: @escaping (Bool) -> Void) {
        self.onChange = onChange
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        registerForTraitChanges([UITraitSceneCaptureState.self]) { (view: CaptureStateView, _) in view.report() }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("CaptureStateView is never decoded") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        report()
    }

    private func report() { onChange(traitCollection.sceneCaptureState == .active) }
}
