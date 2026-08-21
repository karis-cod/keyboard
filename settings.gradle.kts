pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NimbusKey"

// ---------------------------------------------------------------------------
// Module map (SRS §3.2 Component Inventory and Responsibility Boundaries)
//
// Only modules needed for the current roadmap phase are included below.
// Future modules are listed but commented out, and will be uncommented
// module-by-module as their owning phase begins (per the AI Development
// Guide: "Implement one roadmap phase at a time").
// ---------------------------------------------------------------------------

include(":app")
include(":core-designsystem")

// Phase 1 (Keyboard):
include(":ime-service")              // nimbuskey-ime, SRS §3.2

// Phase 3 (Offline Translation) / Phase 4 (Online Translation):
// NOTE: the translation-core / offline-provider / online-provider
// capabilities described in SRS §3.2/§6/§7/§8 were NOT split into
// separate Gradle modules as originally sketched here — they were
// implemented directly inside :ime-service under
// com.nimbuskey.ime.translation.{core,offline,online} (Phases 3B-4.8).
// That package structure already mirrors this module split 1:1, so a
// future extraction into standalone modules (if ever needed) is a
// mechanical move, not a redesign. Left un-extracted deliberately: SRS
// Appendix A's "avoid unnecessary abstractions... not speculatively
// elsewhere" — a solo/AI-assisted V1 has no second consumer of these
// packages yet that would justify the extra module boundary.

// Phase 5 (Licensing):
include(":licensing-client")         // SRS §9

// Phase 0 supporting modules (shared, but not yet populated):
// include(":core-common")
// include(":core-database")
