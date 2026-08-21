plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.nimbuskey.app"
    // Android 10 (API 29) is the supported floor per PRD §3.1a / §10.6.
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nimbuskey.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1-phase0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // Full R8 minification of security/licensing-relevant code is a
            // Phase 5/7 concern (SRS §13.7); the flag is enabled from the
            // start so no build-config migration is needed later.
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core-designsystem"))
    // Pulls in NimbusKeyImeService (SRS §5.1); the <service> declaration in
    // ime-service's own AndroidManifest.xml merges automatically into the
    // final app manifest via this dependency.
    implementation(project(":ime-service"))
    // Phase 5: Device Registration (SRS §9.2, §9.4 step 1) — see
    // NimbusKeyApplication.kt's onCreate().
    implementation(project(":licensing-client"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    // Phase 5: NimbusKeyApplication.onCreate() launches device
    // registration (SRS §9.4 step 1) on an app-scoped Dispatchers.IO
    // coroutine — same two artifacts ime-service already declares
    // explicitly for the same Dispatchers.Main/IO reasons (see that
    // module's build.gradle.kts comment on kotlinx-coroutines-android).
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Phase 3B: NimbusKeyApplication implements Configuration.Provider so
    // WorkManager constructs com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker
    // via HiltWorkerFactory (its dependencies are @Inject, not a no-arg
    // constructor WorkManager's default factory could satisfy).
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
}
