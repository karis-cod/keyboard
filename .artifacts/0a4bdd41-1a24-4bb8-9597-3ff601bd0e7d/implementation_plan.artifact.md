# Fix: Language Pack Discovery and Persistence Issues

This plan addresses the "No language packs found" empty state and the issue where downloaded language packs revert to a "re-download" (Invalid) state after minimizing the app.

## User Review Required

> [!IMPORTANT]
> **Supabase Configuration:** The "No language packs found" issue is primarily caused by using the default placeholder URL in `gradle.properties`. You **must** provide a valid Supabase project reference or deploy the Edge Functions to see the real catalogue.

> [!WARNING]
> **Offline Model Availability:** As noted in the `OUTSTANDING_ISSUES_REPORT.md`, no real MarianMT model files are included in the repository. If you are testing with empty or placeholder files, the ONNX Runtime will fail to load them, triggering the "re-download" (Invalid) state.

## Proposed Changes

### 1. UI & Messaging Improvements

#### [MODIFY] [strings.xml](file:///C:/Users/USER/Downloads/NimbusKey_Multipart_LanguagePacks/NimbusKey/ime-service/src/main/res/values/strings.xml)
- Remove the confusing `(DEBUG: CODE UPDATED)` suffix from `language_packs_empty`.
- Update `language_packs_empty` to suggest checking the server configuration.

### 2. Diagnostics & Robustness

#### [MODIFY] [LanguagePackListViewModel.kt](file:///C:/Users/USER/Downloads/NimbusKey_Multipart_LanguagePacks/NimbusKey/ime-service/src/main/java/com/nimbuskey/ime/language/pack/ui/LanguagePackListViewModel.kt)
- Add logging to `refreshCatalogue` to surface network or parsing errors in Logcat, even if the UI only shows a generic banner.

#### [MODIFY] [OnnxSessionCache.kt](file:///C:/Users/USER/Downloads/NimbusKey_Multipart_LanguagePacks/NimbusKey/ime-service/src/main/java/com/nimbuskey/ime/translation/offline/OnnxSessionCache.kt)
- Enhance logging in `loadFromDisk` to include the absolute paths being checked and the specific error message from ONNX Runtime if a load fails.

#### [MODIFY] [OnnxOfflineTranslationEngine.kt](file:///C:/Users/USER/Downloads/NimbusKey_Multipart_LanguagePacks/NimbusKey/ime-service/src/main/java/com/nimbuskey/ime/translation/offline/OnnxOfflineTranslationEngine.kt)
- Add a check before calling `markInvalid`: if the model file exists but `getOrLoad` failed, log a high-priority warning. This helps distinguish between "files are actually missing" and "ONNX Runtime crashed".

### 3. Build Configuration Instruction

I will provide the user with the exact `gradle.properties` change needed to point to their Supabase project, as this is the root cause of the empty catalogue.

## Verification Plan

### Manual Verification
1. **Catalogue Sync:** Verify that updating `gradle.properties` (or mocking the API response) populates the language pack list.
2. **Persistence:** Download a pack, minimize the app, and verify that the keyboard can still access the pack without it reverting to "Invalid".
3. **Logcat Audit:** Verify that "NimbusKey" tagged logs appear when a download or load fails.

### Automated Tests
- Run `LanguagePackManagerTest` (if it exists) to verify state transitions.
