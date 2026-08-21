# NimbusKey — Android Studio Setup Guide

## Part A: Why Online Translation Currently Cannot Work

- **Missing backend.** `HttpOnlineTranslationProvider`/`TranslateApi`
  are real, correctly-implemented client code — but they call
  `POST {baseUrl}/translate`, and no `translate` Supabase Edge Function
  exists anywhere in this repository (`supabase/functions/` contains
  only `language-packs`). There is no self-hosted inference service
  either — neither was ever in scope for any completed phase.
- **`baseUrl` is a literal placeholder.** `ime-service/build.gradle.kts`
  defaults `SUPABASE_FUNCTIONS_BASE_URL` to
  `https://YOUR_PROJECT_REF.supabase.co/functions/v1` unless overridden
  by the `NIMBUSKEY_SUPABASE_FUNCTIONS_URL` Gradle property (also still
  the placeholder value in `gradle.properties` today).
- **Practical effect today:** every online translation attempt fails
  fast (network/connection error against a domain that doesn't resolve
  to a real service), and `CompositeTranslationEngine` gracefully falls
  back to the offline engine (if a pack is downloaded) or
  `UnavailableTranslationEngine` (if not). Nothing crashes. Nothing is
  silently wrong. It is simply not real yet.
- **What's missing, concretely, to make it real:** either (a) a real
  `translate` Edge Function proxying to a self-hosted inference service,
  or (b) a new `OnlineTranslationProvider` adapter for a commercial
  provider (DeepL recommended for EN↔NL — see the Phase 4.8.1 Online
  Provider Recommendation report already in this project for the full
  comparison). Neither was implemented in this phase, per its
  instruction not to integrate MarianMT *or* a commercial online
  provider yet.

## Part B: Which Configuration Files Will Eventually Require API Keys

| File/Mechanism | What goes there | Status today |
|---|---|---|
| `gradle.properties` (`NIMBUSKEY_SUPABASE_FUNCTIONS_URL`) | Your real Supabase Edge Functions base URL — **not a secret**, just an endpoint | Placeholder |
| Supabase project's own secret store (Edge Function environment/secrets, set via Supabase CLI/Dashboard — **not** this repo) | Any inference-service credential the `translate` Edge Function itself needs to call your backend | Does not exist yet |
| `OnlineTranslationCredentialStore.setConfig(...)` (runtime call, backed by `EncryptedSharedPreferences`) | A commercial provider's API key (e.g. DeepL `Authorization: DeepL-Auth-Key ...`), **if** that path is chosen instead of/alongside self-hosting | No key configured; this is the one sanctioned in-app place a key would ever live |

## Part C: Which Files Should NEVER Contain an API Key

- **Any `.kt` file.** No exception. `OnlineProviderConfig`,
  `TranslateApi`, `HttpOnlineTranslationProvider` are all written to
  read a key from `OnlineTranslationCredentialStore` at runtime — never
  from a compiled-in string literal.
- **`build.gradle.kts` / `libs.versions.toml`.** These are appropriate
  for a *base URL* (not secret) but never for a key.
- **`gradle.properties` checked into version control.** If you ever add
  a local override for testing, put it in a `gradle.properties` entry
  loaded from a file excluded via `.gitignore` (e.g.
  `local.properties`-style), or better, don't put a real secret in any
  Gradle property at all — use `OnlineTranslationCredentialStore` at
  runtime instead, which is what it exists for.
- **`AndroidManifest.xml` `<meta-data>` values.** Trivially extractable
  from a compiled APK; never use this for a secret.
- **Any file under `supabase/` committed to this repo.** Edge Function
  *code* belongs in the repo; Edge Function *secrets* belong in
  Supabase's own secret store, injected as environment variables at
  deploy time, never hardcoded in `index.ts`.

---

## Android Studio Checklist

### Step 1 — What you should see on open

Open the project's root folder (the one containing `settings.gradle.kts`)
directly in Android Studio — do not open `app/` or any submodule folder
individually. You should see four modules in the Project panel:
`app`, `ime-service`, `core-designsystem`, and the root `NimbusKey`
project itself (Gradle scripts). If Android Studio shows only one module
or fails to recognize `ime-service`, you opened the wrong folder or
`settings.gradle.kts` failed to parse — check for a typo before
proceeding.

### Step 2 — How Gradle Sync should work

- Android Studio should prompt to sync automatically on first open; if
  not, use **File → Sync Project with Gradle Files**.
- Requires: JDK 21 available to Android Studio (the project's daemon
  JVM toolchain, `gradle/gradle-daemon-jvm.properties`, requests 21 —
  Android Studio's bundled JBR usually satisfies this automatically),
  network access to `dl.google.com`/`repo.maven.apache.org` (this
  project's dependencies are entirely standard AndroidX/Google/Maven
  Central artifacts — no private/internal repository is referenced
  anywhere in `settings.gradle.kts`), and an installed Android SDK with
  `compileSdk 35` / build-tools available (Android Studio's SDK Manager
  will prompt to install missing pieces automatically on sync).
- Expect sync to take longer on first run (dependency + Gradle
  distribution download) than on subsequent syncs.

### Step 3 — What warnings are acceptable

- Standard Kotlin/Compose lint warnings (unused imports Android Studio
  itself flags for cleanup, `@Composable` preview-function suggestions,
  deprecation notices from AndroidX libraries that still function
  correctly) are acceptable and do not indicate a problem introduced by
  this project's code.
- KSP/Hilt **informational** notes about generated code are normal.
- A Gradle warning about the unrecognized `org.gradle.tooling.parallel`
  property in `gradle.properties` (flagged in the Final Release
  Engineering Audit) is acceptable — it is a no-op, not an error.

### Step 4 — What errors are NOT acceptable

- Any **red** (not yellow) marker in Android Studio's Build panel after
  sync completes.
- `Unresolved reference` errors anywhere in `:ime-service` or `:app` —
  this audit found none in static review, but only a real sync/build
  can catch every case a static review cannot (annotation-processor
  output, generated Hilt/Room code).
- Any Hilt `@InstallIn`/`@Binds` mismatch reported by the Hilt Gradle
  plugin/KSP at build time (this audit traced every binding manually
  and found none, but the compiler is authoritative — see the Build
  Verification Report for what could and could not be checked here).
- A failed Room schema check against `ime-service/schemas/` (the
  exported schema history) — would indicate a Room entity changed
  without a corresponding migration, which did not happen in this
  phase (no `LanguagePackEntity`/DAO file was touched).

### Step 5 — How to run the keyboard

1. Select the `app` run configuration (should be the default after
   sync).
2. Run on a device or emulator running **Android 10 (API 29) or newer**
   (the project's `minSdk`).
3. `MainActivity` launches — this is the companion Settings app, not
   the keyboard itself. A running keyboard is not a launched Activity;
   it's an enabled+selected system input method (Step 6).

### Step 6 — How to enable the keyboard

1. With the app installed (Step 5), go to the device's
   **Settings → System → Languages & input → On-screen keyboard →
   Manage keyboards** (exact path varies by Android version/OEM skin).
2. Enable **NimbusKey**. Android will show a security warning standard
   to all third-party keyboards (it can see everything you type) — this
   is expected system behavior, not a NimbusKey-specific concern.
3. Switch to NimbusKey as the active keyboard: tap into any text field,
   use the keyboard-switch icon/gesture (long-press the spacebar on
   stock Android, or the switch icon in the notification shade), and
   select NimbusKey from the list.

### Step 7 — How to test translation (client-side flow, real regardless of backend status)

1. With NimbusKey active in a text field, open the Translation Panel
   (per the existing Translation UX flow — Phases 4.6.1/4.6.2).
2. Type source text. The panel should show a `Translating` state
   transition, per `TranslationPanelUiState`.
3. **Without any offline pack downloaded and without a real online
   backend**, this will correctly resolve to `UnavailableTranslationEngine`'s
   terminal fallback — an error/unavailable state in the panel, not a
   crash. This is the expected result today; see Steps 8-9 for how to
   get a real result.

### Step 8 — How to verify Offline Translation

**Requires a real language pack, which does not exist in this
repository today** (per the MarianMT Integration Preparation Guide —
no model files are bundled). To verify the *pipeline* (not real
translation quality) before a real MarianMT pack exists, you would need
to construct a minimal synthetic test pack (a tiny ONNX graph matching
`OnnxOfflineTranslationEngine`'s documented I/O contract, plus a
matching `tokenizer.json`) purely to exercise download → verify → load
→ infer → render — this is a testing/QA task, not something this phase
produced. Once a real MarianMT pack exists (per the Implementation
Guide): download it from the Language Downloads screen, wait for
`Downloaded`, disable connectivity, and confirm translation still
produces a result with the offline (not online) badge.

### Step 9 — How to verify Online Translation

**Cannot be verified today — there is nothing real behind it** (Part A
above). Once a real backend or commercial provider adapter exists:
enable connectivity, ensure no offline pack is downloaded for the pair
under test (or that online is deliberately preferred), and confirm a
translation result renders with the online badge and a plausible
latency (SRS §16 <400ms target).

### Step 10 — How to know the project is healthy

- Gradle sync completes with zero red errors (Step 4).
- The app installs and `MainActivity`/Settings screen renders.
- The keyboard enables in system settings and becomes selectable
  (Step 6).
- Typing in the keyboard works with no perceptible lag, independent of
  translation (core typing must never depend on translation working —
  PRD §9.2 Reliability, verified architecturally in every prior audit).
- The Translation Panel opens, transitions through `Loading`, and
  resolves to a clearly-stated unavailable/error state rather than
  hanging or crashing, when neither offline nor online translation is
  real yet — this is the correct, healthy V1 behavior today, not a bug.
