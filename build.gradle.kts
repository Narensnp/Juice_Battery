// Top-level build file.
//
// AGP 9 compiles Kotlin itself ("built-in Kotlin"), so the org.jetbrains.kotlin.android
// plugin is intentionally NOT applied anywhere. AGP ships with a runtime dependency on an
// older Kotlin Gradle Plugin; the classpath entry below pins it to the same Kotlin version
// as the Compose compiler plugin (see "kotlin" in gradle/libs.versions.toml), exactly as
// described in the AGP 9.0 release notes ("Upgrade to a higher KGP version").
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Keep this version identical to `kotlin` in gradle/libs.versions.toml.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
