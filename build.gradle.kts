plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21" apply false
}

// Single entry point for CI: unit tests + debug APK.
tasks.register("ciDebug") { dependsOn(":app:testDebugUnitTest", ":app:assembleDebug") }

// Same, plus the instrumented-test APK (signed with the same debug key as the app of this run):
//   adb install -r app-debug.apk && adb install -r app-debug-androidTest.apk
//   adb shell am instrument -w com.egodivergente.noteshot.test/androidx.test.runner.AndroidJUnitRunner
tasks.register("ciDevice") { dependsOn("ciDebug", ":app:assembleDebugAndroidTest") }

// Store build: unit tests, the minified APK for a test device (qa) and the bundle for Play.
// The bundle is signed only when the NOTESHOT_KEYSTORE_* variables are set.
tasks.register("ciRelease") { dependsOn(":app:testDebugUnitTest", ":app:assembleQa", ":app:bundleRelease") }
tasks.register("ciReleaseApk") { dependsOn(":app:testDebugUnitTest", ":app:assembleRelease") }
