plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.nimbuskey.licensing"
    // Android 10 (API 29) is the supported floor per PRD §3.1a / §10.6.
    compileSdk = 35

    defaultConfig {
        minSdk = 29

        // Base URL for the `licensing` Supabase Edge Function (SRS §12.1,
        // §12.2). Same override mechanism as ime-service/build.gradle.kts'
        // SUPABASE_FUNCTIONS_BASE_URL — one Edge Functions deployment,
        // multiple modules resolving their own function path off it.
        val supabaseFunctionsBaseUrl = (project.findProperty("NIMBUSKEY_SUPABASE_FUNCTIONS_URL")
            as? String)
            ?: "https://YOUR_PROJECT_REF.supabase.co/functions/v1"
        buildConfigField("String", "SUPABASE_FUNCTIONS_BASE_URL", "\"$supabaseFunctionsBaseUrl\"")

        val supabaseAnonKey = (project.findProperty("NIMBUSKEY_SUPABASE_ANON_KEY")
            as? String)
            ?: ""
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")

        // Flagged deviation (see register.ts's own header comment and the
        // Phase 5 writeup): the deployed `licensing` Edge Function requires
        // `organizationId` in POST /devices/register's body, which is NOT
        // part of SRS §12.2's literal request shape. No in-app enrollment
        // mechanism exists yet, so this is supplied as a build-time
        // constant — same override mechanism as the two fields above —
        // rather than invented/hardcoded in source. Confirmed against the
        // live `organizations`/`admin_users` tables before wiring in.
        val organizationId = (project.findProperty("NIMBUSKEY_ORGANIZATION_ID")
            as? String)
            ?: ""
        buildConfigField("String", "ORGANIZATION_ID", "\"$organizationId\"")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // HTTP client for the `licensing` Edge Function (SRS §12.1 "TLS 1.3
    // only"), same artifact ime-service already uses for language-packs.
    implementation(libs.okhttp)

    // Edge Function request/response DTO (de)serialization.
    implementation(libs.kotlinx.serialization.json)

    // Permanent on-device Device ID storage (SRS §9.2 "client persists
    // the returned Device ID in EncryptedSharedPreferences"; §13.1 at-rest
    // encryption).
    implementation(libs.androidx.security.crypto)
}
