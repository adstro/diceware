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

import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Navigation 3 saves its back stack of @Serializable keys.
    alias(libs.plugins.kotlin.serialization)
    // Type-resolved detekt (detektProdDebug): the Compose and coroutine rules that need types.
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
    // Each flavor reads its own src/<flavor>/google-services.json, so prod and beta report to separate Firebase projects.
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

// Crash reports and analytics are collected in release builds only. `-Pdiceware.firebaseCollection=true`, or the same
// key in the git-ignored local.properties, turns them on in debug builds too, to see events in Firebase DebugView.
val debugCollection = (
    providers.gradleProperty("diceware.firebaseCollection").orNull
        ?: rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use {
            Properties().apply { load(it) }.getProperty("diceware.firebaseCollection")
        }
    ) == "true"

// The next release's version and its store build number, shared with iOS (its xcconfigs include the file).
val versionFile = rootProject.file("version.properties")
val versionProperties = versionFile.reader().use { Properties().apply { load(it) } }
val appVersion = versionProperties.getProperty("DICEWARE_VERSION")
    ?.takeIf { Regex("""\d+\.\d+\.\d+""").matches(it) }
    ?: throw GradleException("$versionFile: DICEWARE_VERSION must be MAJOR.MINOR.PATCH, like 0.1.0")
val appBuild = versionProperties.getProperty("DICEWARE_BUILD")?.toIntOrNull()?.takeIf { it > 0 }
    ?: throw GradleException("$versionFile: DICEWARE_BUILD must be a positive integer")

detekt {
    config.setFrom(rootProject.file("config/detekt.yml"))
    buildUponDefaultConfig = true
}

android {
    namespace = "dev.adstro.diceware"
    // Declares the unqualified values/ strings as en-US (res/resources.properties) and lists it as the app's language.
    androidResources { generateLocaleConfig = true }
    lint {
        warningsAsErrors = true
    }
    // Compose UI 1.13 needs compileSdk 37.1.
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.adstro.diceware"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = appBuild
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Each instrumented test starts from a fresh install: no saved settings, no Custom Word Lists.
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }
    buildTypes {
        debug {
            manifestPlaceholders["firebaseCollection"] = debugCollection.toString()
            // A debug build carries the version it leads up to, so it is never mistaken for a shipped one.
            versionNameSuffix = "-SNAPSHOT"
        }
        release {
            manifestPlaceholders["firebaseCollection"] = "true"
            optimization { enable = true }
            // CI builds never ship, so their R8 mapping files would only clutter Crashlytics.
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = providers.environmentVariable("CI").orNull != "true"
            }
        }
    }
    flavorDimensions += "channel"
    productFlavors {
        create("prod") { dimension = "channel" }
        // A separate app ID so beta installs beside prod and its crash reports stay apart.
        create("beta") {
            dimension = "channel"
            applicationIdSuffix = ".beta"
        }
    }
    // The bundled EFF Word Lists live once at the repo root and are shared with iOS.
    sourceSets.getByName("main").assets.directories.add("../wordlists")
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }
}

// Line coverage of the app from its unit tests may not drop below today's level.
kover { reports { variant("prodDebug") { verify { rule { minBound(91) } } } } }

kotlin {
    jvmToolchain(21)
    compilerOptions { allWarningsAsErrors = true }
}

dependencies {
    detektPlugins(libs.compose.rules.detekt)
    detektPlugins(libs.detekt.ktlint)
    implementation(projects.shared)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    // Window size classes for the adaptive Generator layout.
    implementation(libs.androidx.window.core)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestUtil(libs.androidx.test.services)
}
