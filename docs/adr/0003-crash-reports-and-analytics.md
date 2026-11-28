# Crash reports and analytics, in release builds only

Release builds of both apps send crash reports (Firebase Crashlytics) and anonymous usage statistics (Google Analytics for Firebase) to Google, always: there is no consent prompt and no setting to turn them off. We chose this so the owner can diagnose issues in the field, and we accept that the About screen must say so plainly. Debug builds collect nothing, so developers don't skew the data.

## Decisions

- **Two Firebase projects.** Prod (`dev.adstro.diceware`) and beta (`dev.adstro.diceware.beta`) each report to their own project, on both platforms. Android picks `src/<flavor>/google-services.json`; iOS copies `Firebase/<Prod|Beta>/GoogleService-Info.plist` into the bundle per build configuration.
- **Collection follows the build type.** Android sets the collection meta-data from a manifest placeholder, iOS sets the Info.plist keys from a build setting. Both are off in every debug build and on in every release build. A developer can turn collection on for a local debug build to use DebugView; the override lives outside tracked files (see AGENTS.md).
- **No advertising.** The advertising ID is not collected and ad personalization is off by default on both platforms. On iOS the app links `FirebaseAnalyticsCore`, not `FirebaseAnalytics`, which links AdSupport, so the app never needs the App Tracking Transparency prompt.
- **Automatic collection only.** No custom events, user properties or custom keys. The SDKs' own collection is all that is sent.
- **Firebase stays out of the shared core.** Each app talks to Firebase itself, so the core stays free of a platform SDK.

## Hard rule: nothing sent may reveal a Passphrase

Crashlytics uploads exception messages verbatim, and the Words, Rolls, dice entries, Separators and generated text must never reach Firebase. Every thrown or fatal error message is a fixed string with no interpolated value from the user, a Roll or a Word List. A new `throw`, `error`, `require`, `check`, `fatalError` or `preconditionFailure` follows the same rule. Custom log lines and custom keys are not used. This is why the exception types that carried an `ImportError` or a Roll in their message now carry a fixed one.

## Consequences

- CI and every build need the real config files committed (`google-services.json` per flavor, `GoogleService-Info.plist` per project), or the Android Gradle plugin and the iOS copy step fail.
- The iOS release configurations run the Crashlytics dSYM upload script.
