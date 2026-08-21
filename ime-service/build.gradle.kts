plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // Phase 3B: LanguagePackApiModels.kt (SRS §12.4 DTOs) and the on-device
    // manifest.json model (SRS §7.2) are @Serializable data classes.
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.nimbuskey.ime"
    // Android 10 (API 29) is the supported floor per PRD §3.1a / §10.6.
    compileSdk = 35

    defaultConfig {
        minSdk = 29

        // Phase 3B: base URL for Supabase Edge Functions (SRS §12.1
        // "/v1/..." paths, §20.1 environments). Overridable per build via
        // -PNIMBUSKEY_SUPABASE_FUNCTIONS_URL=... or gradle.properties,
        // rather than hardcoded in LanguagePackApi, so Development/
        // Staging/Production (SRS §20.1) never require a code change.
        val supabaseFunctionsBaseUrl = (project.findProperty("NIMBUSKEY_SUPABASE_FUNCTIONS_URL")
            as? String)
            ?: "https://YOUR_PROJECT_REF.supabase.co/functions/v1"
        buildConfigField("String", "SUPABASE_FUNCTIONS_BASE_URL", "\"$supabaseFunctionsBaseUrl\"")

        // Phase 4.8.6 fix: pass the Supabase Anon Key from gradle.properties
        // into BuildConfig so LanguagePackApi can use it for auth.
        val supabaseAnonKey = (project.findProperty("NIMBUSKEY_SUPABASE_ANON_KEY")
            as? String)
            ?: ""
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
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
        buildConfig = true
    }
}

// Phase 3B: Room schema export (SRS §11.1 additive-migration discipline —
// having the schema history on disk is what makes a future migration
// reviewable/testable rather than trusted by inspection alone).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core-designsystem"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // ViewModelStoreOwner / ViewTreeViewModelStoreOwner support for hosting
    // Compose inside an InputMethodService (SRS §5.1, §5.4).
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    // SavedStateRegistryOwner / ViewTreeSavedStateRegistryOwner support,
    // required by ComposeView before setContent() is called.
    implementation(libs.androidx.savedstate.ktx)

    implementation(libs.kotlinx.coroutines.core)
    // Critical Phase 2 fix: without this artifact, Dispatchers.Main.immediate
    // (used by KeyboardViewModel, TranslationPanelViewModel, and
    // LanguageSelectionViewModel to build their CoroutineScope) throws
    // IllegalStateException the instant it's accessed — which happens
    // synchronously inside NimbusKeyImeService.onCreate(), crashing the IME
    // process before onCreateInputView() ever runs. This is why the keyboard
    // was selectable in system Settings (manifest/method.xml only) but never
    // actually appeared when a text field was focused (service startup crash).
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    // Phase 3B UI Polish: official Material Design icon set for the
    // Translation Panel — see gradle/libs.versions.toml.
    implementation(libs.androidx.compose.material.icons.extended)
    // AnimatedVisibility/fadeIn/fadeOut/expandVertically/shrinkVertically
    // (TranslationPanelHost.kt) live in the full animation module, not in
    // animation-core or foundation — see BUILD_REPORT.md Issue #1.
    implementation(libs.androidx.compose.animation)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Phase 3B — Language Pack Manager persistence (SRS §11.8 mirror, §7.2).
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Phase 3B — resumable background downloads (SRS §7.3) with Hilt-aware
    // worker construction.
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Phase 3B — HTTP client for the language-packs Edge Function and
    // range-request model downloads.
    implementation(libs.okhttp)

    // Phase 3B — manifest.json / Edge Function DTO (de)serialization.
    implementation(libs.kotlinx.serialization.json)

    // Phase 3B — encrypted on-device storage primitives (SRS §7.2, §13.1).
    implementation(libs.androidx.security.crypto)

    // Phase 3B — offline on-device translation inference (SRS §4.2, §7.1).
    implementation(libs.onnxruntime.android)
}
