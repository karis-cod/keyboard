# NimbusKey — Remaining Manual Configuration Checklist (Final Release)

This supersedes/consolidates the Phase 4.8.2 checklist with anything new
from this pass. Nothing here is a code defect — everything below
requires a human decision, a real account, a real secret, or real build
tooling this repository intentionally does not contain.

## Build Environment (new to this pass — required before anything else)

- [ ] **Android SDK**, `compileSdk 35` platform + build-tools installed
      (Android Studio's SDK Manager will offer this automatically on
      first sync).
- [ ] **JDK 21** available to Android Studio/Gradle (the project's
      daemon JVM toolchain target — Android Studio's bundled JBR
      typically satisfies this without a separate install).
- [ ] **Network access** to `dl.google.com` and Maven Central — required
      for every dependency in this project; this review environment had
      neither, which is why no real build could be run here (see Build
      Verification Report).
- [ ] A **physical device or emulator, Android 10+**, to actually test
      the IME — a keyboard cannot be meaningfully exercised headlessly.

## Backend / Infrastructure

- [ ] Real Supabase project; set `NIMBUSKEY_SUPABASE_FUNCTIONS_URL` in
      `gradle.properties` (currently the literal placeholder
      `https://YOUR_PROJECT_REF.supabase.co/functions/v1`).
- [ ] Deploy the existing `supabase/functions/language-packs/` Edge
      Function to that project via the Supabase CLI.
- [ ] Build and deploy a real `translate` Edge Function + backing
      inference service, **or** integrate a commercial provider adapter
      (DeepL recommended — see the existing Phase 4.8.1 recommendation
      report in this project) — neither exists yet, correctly, per every
      phase's scope to date.
- [ ] Produce real MarianMT-derived language packs per the MarianMT
      Implementation Guide (model export, quantization, SentencePiece
      tokenizer, packaging, checksum, publish) — no model files exist in
      this repository.

## Secrets

- [ ] Supabase project URL + keys, for Edge Function deployment.
- [ ] A commercial provider API key (only if that online-translation
      path is chosen), supplied exclusively via
      `OnlineTranslationCredentialStore.setConfig()` at runtime — never
      hardcoded anywhere in source, per the Android Studio Setup Guide's
      Part C.

## Explicitly Deferred to Phase 5 (Not a Gap — By Design)

- [ ] Device-scoped Supabase Authentication (both `LanguagePackApi.kt`
      and `TranslateApi.kt` carry their own `TODO(Phase 5 — Licensing)`
      markers at the exact call sites that will need it).
- [ ] Device ID registration, Approval Code issuance/redemption, Admin
      Dashboard, capacity pools — none started, correctly out of scope.
- [ ] Real `app.versionName` propagation into
      `LanguagePackDownloadWorker` (currently a placeholder pending a
      real release-versioning scheme).

## Already Handled — Not On You

- Password/secure-field exclusion (verified end-to-end, twice).
- Encrypted local credential/config storage.
- Manifest/exported-component hygiene.
- DI graph correctness (every binding manually traced this pass).
- Offline/online provider fallback logic.
