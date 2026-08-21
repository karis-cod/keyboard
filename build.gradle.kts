// Top-level build file — plugin declarations only (no repositories here,
// resolution is centralized in settings.gradle.kts per Gradle best practice).

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // Phase 3B: needed by ime-service for @Serializable manifest/API DTOs
    // (SRS §7.2, §12.4).
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}
