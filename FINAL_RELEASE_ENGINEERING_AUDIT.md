# NimbusKey — Final Release Engineering Audit

**Purpose:** last review before this project leaves Claude and is opened
in Android Studio by a human developer. This audit re-covers the full
project (it does not assume the Phase 4.8.2 audit is still fresh) and
adds coverage of files not individually inspected in that pass:
`settings.gradle.kts`, `gradle.properties`, the Gradle wrapper/AGP/Kotlin
version matrix, `NimbusKeyApplication`, `MainActivity`, `app`'s and
`core-designsystem`'s `build.gradle.kts`, and every `@Module` in the
project cross-checked against the interfaces it binds.

## What Was Reviewed This Pass

- `settings.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/gradle-daemon-jvm.properties`, `gradle/libs.versions.toml`
- `app/build.gradle.kts`, `core-designsystem/build.gradle.kts`, root `build.gradle.kts` (already reviewed for `ime-service/build.gradle.kts` in the prior phase)
- `NimbusKeyApplication.kt`, `MainActivity.kt`
- Every `@Module` in `:ime-service` (`OnlineTranslationModule`, `OfflineTranslationModule`, `TranslationDomainModule`, `TranslationEngineModule`, `LanguageDetectionModule`, `KeyboardModule`, `LanguagePackModule`) — read in full, not sampled
- The full interface hierarchy `TranslationEngine` ← `OfflineTranslationProvider` / `OnlineTranslationProvider`, to confirm every `@IntoSet`/`@Binds` target actually satisfies the interface it's bound as
- Re-confirmed (spot-check) that `KeyboardViewModel`'s and `TranslationPanelViewModel`'s manually-built `CoroutineScope`s are cancelled in `NimbusKeyImeService.onDestroy()`, and that `MainActivity`'s `DisposableEffect` blocks call `onCleared()` on `LanguageSelectionViewModel`/`LanguagePackListViewModel`

Everything covered in the Phase 4.8.2 audit (offline engine, tokenizer,
online client, secure-field exclusion, manifest hygiene, risk-pattern
greps) was not re-litigated in detail here since it was already
verified against the identical, unmodified source — see that phase's
Final Engineering Report for those findings, which still hold because no
functional file has changed since.

## Findings

### No build-blocking or crash-risk issues found

- **DI graph:** every `@Binds`/`@Provides` target type-checks against
  its declared return type. Specifically verified:
  `OfflineTranslationProvider : TranslationEngine` and
  `OnlineTranslationProvider : TranslationEngine` both genuinely extend
  `TranslationEngine`, so `TranslationEngineModule`'s
  `@IntoSet abstract fun bindOfflineTranslationProvider(impl:
  OfflineTranslationProvider): TranslationEngine` and
  `OnlineTranslationModule`'s equivalent for
  `HttpOnlineTranslationProvider` are both valid Kotlin, not just
  intent. No module binds a type to an interface it doesn't implement.
- **No duplicate bindings.** Every interface (`TranslationRepository`,
  `LanguageRegistry`, `ModelLoader`, `OfflineTranslationProvider`,
  `ConnectivityObserver`, `OnlineTranslationCredentialStore`,
  `SuggestionProvider`, `DictionaryProvider`, `LanguageDetector`) has
  exactly one non-multibound `@Binds` target; the `Set<TranslationEngine>`
  and `Set<LanguagePackEvictionListener>` multibindings are the only
  intentional multi-target bindings, and each has a distinct,
  non-overlapping membership.
- **`NimbusKeyApplication`** correctly implements
  `Configuration.Provider` with `HiltWorkerFactory`, matching
  `LanguagePackModule.provideWorkManager()`'s doc claim that WorkManager
  initialization is owned there — re-verified directly, not just
  trusted from a comment.
- **`MainActivity`** correctly disposes every manually-constructed
  ViewModel-equivalent it owns (`languageSelectionViewModel`,
  `languagePackListViewModel`) via `DisposableEffect { onDispose { ...
  onCleared() } }` — no leaked scope on Activity destruction/recreation.
- **Module/version consistency:** `agp = 8.13.2`, `kotlin = 2.0.21`,
  `ksp = 2.0.21-1.0.28` (correctly paired to the same Kotlin version —
  KSP version mismatches are a common source of silent annotation-
  processing failures, and this pairing is correct), Gradle wrapper
  `9.3.0`, daemon JVM toolchain `21`, all three Android modules'
  `compileSdk 35` / `minSdk 29` / Java 17 source/target — all consistent
  across `app`, `ime-service`, and `core-designsystem`.

### One documentation-drift issue found and corrected

`settings.gradle.kts`'s module map comment still described
`translation-core`/`offline-provider`/`online-provider` as **future,
not-yet-created** Gradle modules ("Phase 3 (Offline Translation) / Phase
4 (Online Translation)"). This is stale: that functionality has been
fully implemented since Phase 3B–4.8, as real code, directly inside
`:ime-service` under `com.nimbuskey.ime.translation.{core,offline,online}`
— it was never actually split into separate modules, and the comment
was never updated to say so. This has no functional/build effect
(commented-out `include(...)` lines are inert), but it actively misleads
a new developer reading the module map about what exists versus what's
still unbuilt — directly contrary to this phase's goal of a project
"another Android developer can... understand." **Corrected**: the
comment now states plainly that this capability lives inside
`:ime-service`'s package structure today, and that a future extraction
into standalone modules (if ever needed) would be a mechanical move,
not a redesign.

### One config item flagged, not changed

`gradle.properties` contains `org.gradle.tooling.parallel=true`,
labeled "Enabled parallel sync for Gradle 9.4+". The project's actual
Gradle wrapper is `9.3.0`. This is not a recognized, documented Gradle
property as of this project's Gradle version — unrecognized entries in
`gradle.properties` are silently ignored by Gradle rather than causing a
build failure, so this is not a build-blocker, but it is presently a
no-op line. **Not changed**, per this audit's "fix genuine problems,
don't redesign" mandate — removing it is a judgment call for whoever
next updates the Gradle wrapper version, not a correction this pass
needed to make. Flagged in the Outstanding Issues Report for visibility.

## Files Changed This Pass

| File | Change | Risk |
|---|---|---|
| `settings.gradle.kts` | Comment-only correction of stale module-map documentation | None — no functional/build line changed |

No other file was modified. Everything else audited this pass was
confirmed already correct.

## Verdict

No build errors, missing imports, missing bindings, missing Gradle
dependencies, duplicate implementations, wrong dependency scopes,
lifecycle bugs, coroutine leaks, threading problems, memory leaks,
resource leaks, or null-safety issues were found in this pass, beyond
the one comment already corrected above. Combined with the Phase 4.8.2
audit's findings (still valid, since no functional file has changed
since), this project is internally consistent and ready to be opened in
Android Studio.
