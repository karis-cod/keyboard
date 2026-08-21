# NimbusKey — Build Verification Report

## Honest Statement on Build Verification

**A real Gradle build was NOT executed in this environment, and this
report does not claim otherwise.** Confirmed directly before writing
this report:

```
$ which java javac
/usr/bin/java              (JDK present, no javac — JRE only)
$ echo $ANDROID_HOME
(empty — no Android SDK configured)
$ curl -sS --max-time 3 https://dl.google.com
Host not in allowlist: dl.google.com. Add this host to your network
egress settings to allow access.
```

This environment has:
- No Android SDK (no `compileSdk 35` platform, no build-tools, no AAPT2).
- No network egress to `dl.google.com` or Maven Central — the two
  repositories `settings.gradle.kts` declares as this project's sole
  dependency sources — so even if an SDK were present, Gradle could not
  resolve `com.android.library`, AndroidX, Hilt, Room, WorkManager,
  OkHttp, or `com.microsoft.onnxruntime:onnxruntime-android`.
- A bare JDK only, sufficient for reading/editing source files but not
  for compiling an Android project.

**Consequence:** `./gradlew assembleDebug` (or any Gradle task) could
not be run, and this report makes no claim about compilation success.
Every finding in the accompanying audit reports is from **static
review** — reading source files, tracing type signatures by hand,
cross-referencing `@Binds`/`@Provides` declarations against the
interfaces they target, and checking version-catalog consistency — not
from a compiler.

## What Static Review Can and Cannot Catch

| Category | Can static review catch it? | Confidence |
|---|---|---|
| Missing/mismatched imports | Partially — spot-checked, not exhaustively verified per-file | Medium |
| `@Binds` target doesn't implement the declared return type | Yes — manually traced every binding's interface hierarchy this pass | High |
| Duplicate/conflicting Hilt bindings | Yes — every `@Module` was read in full and cross-referenced | High |
| Version-catalog inconsistency (mismatched library versions) | Yes — every `libs.versions.toml` entry checked | High |
| KSP annotation-processing failures (Room/Hilt codegen errors) | **No** — only a real build invokes KSP | None |
| Resource-linking errors (AAPT2) | **No** — only a real build runs AAPT2 | None |
| Kotlin compiler type-inference errors not visible from manual reading | **No** — a human/LLM reading code can miss what `kotlinc` would catch | Low-Medium |
| Gradle/AGP/Kotlin/KSP version-compatibility issues (e.g. AGP 8.13.2 vs Gradle 9.3.0) | Partially — versions were cross-referenced against each other for internal consistency, but actual AGP↔Gradle compatibility can only be confirmed by Gradle itself at sync time | Low |
| Runtime crashes (NPEs, lifecycle misuse under real Android conditions) | Partially — `!!`/`GlobalScope`/lifecycle patterns were grepped and manually traced, but only a real device/emulator run proves runtime correctness | Medium |

## What Was Verified, Concretely, This Pass

- Every `@Module`'s `@Binds`/`@Provides` declarations, cross-referenced
  against the actual interface each target class implements (confirmed
  `OfflineTranslationProvider : TranslationEngine`,
  `OnlineTranslationProvider : TranslationEngine`, etc. — not assumed).
- `NimbusKeyApplication`'s `Configuration.Provider` implementation
  against `LanguagePackModule.provideWorkManager()`'s documented
  assumption.
- `MainActivity`'s `DisposableEffect`/`onCleared()` pairing for every
  manually-constructed ViewModel-equivalent it owns.
- Full version-catalog cross-reference: AGP, Kotlin, KSP, Hilt, ONNX
  Runtime, Room, WorkManager versions — internally paired correctly
  (e.g. KSP `2.0.21-1.0.28` correctly matches Kotlin `2.0.21`).
- Gradle wrapper (`9.3.0`) and daemon JVM toolchain (`21`) present and
  self-consistent; `sourceCompatibility`/`targetCompatibility`/
  `jvmTarget` all `17` across all three Android modules.
- Manifest merge correctness (single `<service>` declaration in
  `ime-service`, no duplicate/competing declaration in `app`).
- Project-wide risk-pattern greps (`!!`, `GlobalScope`,
  `printStackTrace`, stray `println`, hardcoded secrets/URLs) — zero
  hits, re-confirmed this pass.

## Recommendation

Before relying on this project further, run a real build on a machine
with an Android SDK and unrestricted network access:

```
./gradlew assembleDebug --stacktrace
```

If that succeeds, additionally run:

```
./gradlew :ime-service:testDebugUnitTest :app:testDebugUnitTest
```

(No test sources currently exist in this project — this command
existing is expected to report "no tests found," not a failure; it is
listed here as a health-check command for whenever tests are added, not
a claim that tests exist today.)

This report should not be read as "the project builds" — it should be
read as "the project has been reviewed as thoroughly as static analysis
allows, and nothing found in that review would be expected to prevent a
successful build," which is a narrower and more honest claim.
