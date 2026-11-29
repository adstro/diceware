package dev.adstro.diceware

import co.touchlab.crashkios.crashlytics.enableCrashlytics
import co.touchlab.crashkios.crashlytics.setCrashlyticsUnhandledExceptionHook

/**
 * Reports an uncaught Kotlin exception to Crashlytics with its type, message and frames, instead of a bare SIGABRT.
 * Call once at app start, after `FirebaseApp.configure()`.
 */
fun installCrashReporting() {
    enableCrashlytics()
    setCrashlyticsUnhandledExceptionHook()
}
