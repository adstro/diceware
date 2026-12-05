# Diceware

## Hard rule: Words come only from Rolls

A Word is ALWAYS chosen by a Roll of dice (each die 1–6) resolved against the Word List, and a Passphrase is built by repeating that once per Word. In random mode the secure random generator rolls each die individually; in Dice Mode the user enters the dice. NEVER pick a Word from a single random number or index into the Word List directly, even though it would be mathematically equivalent. Digits and symbols are also chosen by Rolls (two dice each). See `docs/adr/0002-words-come-only-from-rolls.md`.

## American English (en-US)

Write everything in American English: code identifiers, UI strings, comments, tests, docs, commit messages and issues ("capitalize", "canceled", "favor", "color"). en-US is the declared default language on both platforms. CI runs `codespell` with the British-to-American dictionary (config in `.codespellrc`), so run `git ls-files -z | xargs -0 pipx run codespell==2.4.3` from the repo root before committing (tracked files only, as CI checks them). The EFF Word Lists in `wordlists/` are third-party data and are never respelled.

## Static analysis

CI fails on any finding, so run these before committing:

- Kotlin and Compose (shared core and Android app): `./gradlew detekt :shared:detektMainAndroid :shared:detektHostTestAndroid :androidApp:detektProdDebug :androidApp:detektProdDebugUnitTest :androidApp:detektProdDebugAndroidTest`, configured in `config/detekt.yml`. The plain `detekt` task covers every source file; the others add type resolution, which the coroutine, null-safety and many Compose rules need. detekt also runs ktlint's formatting rules; `./gradlew detekt --auto-correct` fixes most of them.
- Kotlin compiler: every warning is an error (`allWarningsAsErrors`), in the core and the Android app.
- Android: `./gradlew :androidApp:lintProdDebug :androidApp:lintProdRelease`, which treat warnings as errors. Some checks run only on release. They cover the Android app only: AGP 9.3's KMP library plugin has no lint for the core's main code, which detekt covers instead.
- Test coverage (Kover): `./gradlew :shared:koverVerifyAndroid :androidApp:koverVerifyProdDebug` runs the JVM tests and fails if line coverage falls below the minimum in each module's build file (shared 98%, app 91%). Raise a minimum as coverage grows, in the build file and in `scripts/analysis-exceptions.py`; lowering one, or excluding code from coverage, is a bypass.
- iOS tests and coverage: `xcodebuild test -project iosApp/iosApp.xcodeproj -scheme iosApp -destination "platform=iOS Simulator,name=<iPhone>" CODE_SIGNING_ALLOWED=NO -resultBundlePath <dir>/iosApp.xcresult` builds once and runs the unit tests (`iosAppTests`, Swift Testing) and the UI tests (`iosAppUITests`, XCUITest) on one simulator; then `python3 scripts/ios-coverage.py <dir>/iosApp.xcresult` fails if the app target's line coverage falls below `MIN_LINE_COVERAGE` in that script (92%). Raise it as coverage grows, in the script and in `scripts/analysis-exceptions.py`; lowering it is a bypass. UI tests launch the app with `-resetForUITests` (default settings, no Custom Word Lists) and `DICEWARE_OPEN_FILE=<path>` (open a file as "Open in…" does), read only in debug builds (`iosApp/iosApp/UITestHooks.swift`). They never use the network.
- Instrumented tests (Android app, end to end on an emulator or device): `./gradlew :androidApp:connectedProdDebugAndroidTest`, in `androidApp/src/androidTest`. Each test starts from a fresh install (Android Test Orchestrator clears the app's data), and the run uninstalls the app afterwards, so use an emulator no other project is testing on at the same time. CI runs them on an API 36 emulator.
- Swift and SwiftUI: `swiftlint lint` from `iosApp/` (0.65.1, configured in `iosApp/.swiftlint.yml`).
- Swift compiler: the iOS project builds in Swift 6 language mode (data races are errors) with `SWIFT_TREAT_WARNINGS_AS_ERRORS`, so every compiler warning fails the build. Set both in `iosApp/project.yml` and regenerate with XcodeGen.

Fix a finding rather than silencing it. A bypass is anything that stops an analyzer reporting: `@Suppress`, `tools:ignore`, a `swiftlint:disable` or `codespell:ignore` comment, a rule turned off or narrowed in an analyzer's config, a skipped path, a baseline, or a warnings-as-errors setting turned off. Every bypass needs a line in `config/analysis-exceptions.txt`, and CI (`python3 scripts/analysis-exceptions.py`) fails on any that's missing. Before adding one, run `/interrogate` on it and get the project owner's approval. Approval is only for a genuine false positive or a deliberate design choice, scoped to that one spot, with a one-line reason. Remove a line when its bypass goes.

## Crash reports and analytics (Firebase)

Release builds send Crashlytics reports and Analytics statistics; debug builds (`prodDebug`, `betaDebug`, iOS `Debug`, `BetaDebug`) collect nothing. See `docs/adr/0003-crash-reports-and-analytics.md`.

- HARD RULE: nothing sent to Firebase may contain or help reveal a Passphrase. Crashlytics uploads exception messages verbatim, so every `throw`, `error(...)`, `require`/`check` message, `fatalError` and `preconditionFailure` is a fixed string. Never interpolate a Word, Roll, dice entry, Separator, Passphrase or Word List content into one, and never add custom events, keys or log lines.
- Config files (one Firebase project each for prod and beta): `androidApp/src/prod/google-services.json`, `androidApp/src/beta/google-services.json`, `iosApp/Firebase/Prod/GoogleService-Info.plist`, `iosApp/Firebase/Beta/GoogleService-Info.plist`. A build phase copies the right plist into the iOS app per configuration.
- Collect in a local debug build (to see events in Firebase DebugView). Android: `./gradlew -Pdiceware.firebaseCollection=true ...`, or `diceware.firebaseCollection=true` in the git-ignored `local.properties`. iOS: create the git-ignored `iosApp/Firebase/Local.xcconfig` containing `FIREBASE_COLLECTION_ENABLED = YES`, or pass `FIREBASE_COLLECTION_ENABLED=YES` to `xcodebuild`. Collection also switches on the dSYM and its Crashlytics upload (the "Upload dSYMs to Crashlytics" run script), so the override's crash reports are symbolicated; a normal debug build makes no dSYM and skips the upload.
- Release builds upload their symbols to Crashlytics, like the iOS dSYM: the Android release build uploads its R8 mapping file, except in CI (the `CI` environment variable is `true`), whose builds never ship. Ship the exact build that uploaded; a rebuild makes a new mapping file.
- The app version lives only in `version.properties` at the repo root, read by Gradle and included by the iOS xcconfigs. `DICEWARE_VERSION` is the next release as `MAJOR.MINOR.PATCH`; release builds carry it as is and debug builds add `-SNAPSHOT` (Maven style). `DICEWARE_BUILD` is the store build number (Android `versionCode`, iOS `CFBundleVersion`) and must increase for every store upload. The file parses as both Java properties and xcconfig, so it has no comments. Crash reports carry the version.
- The shared core's iOS source set uses Touchlab CrashKiOS (`installCrashReporting()`, called after `FirebaseApp.configure()`) so an uncaught Kotlin exception reaches Crashlytics with its type, message and frames. It only bridges to the Crashlytics linked into the app; the core never links the Firebase SDK. Its messages are uploaded, so the hard rule above applies to them.
- iOS links `FirebaseAnalyticsCore`, never `FirebaseAnalytics` (which links AdSupport and would need the App Tracking Transparency prompt).

## App icon

`scripts/generate-app-icons.py` generates every app icon, for prod (a white die on an indigo gradient) and beta (a white die with black pips on red): the Android adaptive icon layers (`ic_launcher_monochrome.xml` in `main`, `ic_launcher_background.xml` and `ic_launcher_foreground.xml` in `main` and `beta`), the iOS `AppIcon` and `AppIcon-Beta` icon sets (light, dark and tinted) and the two Play Store icons in `design/`. Never hand-edit those files; change the script and rerun it from the repo root with `uvx --with resvg-py==0.5.0 --with pillow==13.0.0 python scripts/generate-app-icons.py`.

## Android work

Always use the installed Android skills for Android work:

- Interact with emulators and devices (create/boot AVDs, install, launch, screenshot, inspect UI) through the `android-cli` skill.
- Check Android code against the matching best-practice skill before calling it done: `edge-to-edge`, `adaptive`, `navigation-3`, `testing-setup`, `android-intent-security` (share-sheet import), `android-permissions-security`, `jetpack-compose-performance`, `anr-audit-and-fix`, `r8-analyzer`.

## Agent skills

### Issue tracker

Issues and specs live in GitHub Issues for adstro/diceware (via `gh`). See `docs/agents/issue-tracker.md`.

### Triage labels

Default five-role vocabulary (needs-triage, needs-info, ready-for-agent, ready-for-human, wontfix). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: root `GLOSSARY.md` + `docs/adr/`. See `docs/agents/domain.md`.
