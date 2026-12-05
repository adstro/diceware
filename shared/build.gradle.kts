/*
 * Copyright 2026 Adam Stroud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.skie)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
}

detekt {
    config.setFrom(rootProject.file("config/detekt.yml"))
    buildUponDefaultConfig = true
}

// Line coverage of the shared code from the JVM (Android host) tests may not drop below today's level.
kover { reports { variant("android") { verify { rule { minBound(98) } } } } }

dependencies {
    detektPlugins(libs.compose.rules.detekt)
    detektPlugins(libs.detekt.ktlint)
}

kotlin {
    jvmToolchain(21)
    // Kotlin compiler warnings fail the build, as Swift ones do on iOS.
    compilerOptions { allWarningsAsErrors = true }
    android {
        namespace = "dev.adstro.diceware.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest {}
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework { baseName = "Shared"; isStatic = true }
    }
    sourceSets {
        commonMain.dependencies {
            // api: screen state is exposed to the apps as StateFlow.
            api(libs.kotlinx.coroutines.core)
            implementation(libs.androidx.datastore.preferences.core)
            // api: apps hand imports to the core as an okio Source.
            api(libs.okio)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
        }
        androidMain.dependencies { implementation(libs.ktor.client.okhttp) }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            // Only bridges uncaught Kotlin exceptions to the Crashlytics the app links; the Firebase SDK stays in the app.
            implementation(libs.crashkios.crashlytics)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okio.fakefilesystem)
            implementation(libs.ktor.client.mock)
        }
    }
}

// NoWeakRandomnessTest reads the main sources, so a comment-only change must still re-run it.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src") { include("*Main/**/*.kt") }).withPathSensitivity(PathSensitivity.RELATIVE)
}

skie {
    // No build analytics leave the machine (privacy stance).
    analytics { disableUpload.set(true) }
}
