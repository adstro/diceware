import SwiftUI
import Testing
import UIKit
@testable import iosApp

@MainActor
struct PrivacyTests {
    @Test func copyPutsThePassphraseOnThePasteboard() {
        let pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: pasteboard.name) }

        PassphraseClipboard.copy("abacus zoom kettle", to: pasteboard)

        #expect(pasteboard.string == "abacus zoom kettle")
    }

    @Test func copiedPassphraseIsLocalOnlyAndExpiresAfter60Seconds() {
        let now = Date(timeIntervalSince1970: 1_000)
        let options = PassphraseClipboard.options(now: now)

        #expect(options[.localOnly] as? Bool == true)
        #expect(options[.expirationDate] as? Date == Date(timeIntervalSince1970: 1_060))
    }

    @Test func copyConfirmationSaysWhenTheClipboardClears() {
        #expect(PassphraseClipboard.confirmation == "Copied. Clears from the clipboard in 60 seconds.")
    }

    @Test func copiedPassphraseIsGoneOnceExpired() {
        let pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: pasteboard.name) }

        PassphraseClipboard.copy("abacus zoom kettle", to: pasteboard, now: Date().addingTimeInterval(-61))

        #expect(pasteboard.string == nil)
    }

    @Test func privacyCoverShowsWheneverTheSceneIsNotActive() {
        #expect(PrivacyCover.isShown(in: .background, captured: false))
        #expect(PrivacyCover.isShown(in: .inactive, captured: false))
        #expect(!PrivacyCover.isShown(in: .active, captured: false))
    }

    @Test func privacyCoverShowsWhileTheScreenIsCaptured() {
        #expect(PrivacyCover.isShown(in: .active, captured: true))
    }

    @Test func captureStateViewReportsWhenTheScreenStartsAndStopsBeingCaptured() {
        var reports: [Bool] = []
        let view = CaptureStateView { reports.append($0) }
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 100, height: 100))
        window.addSubview(view)

        view.traitOverrides.sceneCaptureState = .active
        view.updateTraitsIfNeeded()
        view.traitOverrides.sceneCaptureState = .inactive
        view.updateTraitsIfNeeded()

        #expect(reports.first == false)
        #expect(reports.dropFirst() == [true, false])
    }
}
