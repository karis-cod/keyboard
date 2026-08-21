# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Fixed
- **Download Pipeline Robustness**: Improved `LanguagePackDownloadWorker` to prevent infinite retry loops on permanent failures (4xx, 5xx, checksum mismatch). The worker now distinguishes between transient network errors and permanent configuration or server-side issues.
- **Offline Download Diagnostics**: Added detailed diagnostic logging to the worker that captures HTTP status codes, failing URLs, exception types, and stack traces.
- **Edge Function Hardening**: Simplified the `handleFileDownload` query in the `language-packs` Edge Function, removing a fragile join that was the source of high 5XX error rates.
- **Credential Integration**: Updated `LanguagePackApi` to support production Supabase auth using the real `SUPABASE_ANON_KEY` supplied via build configuration.
- **Gesture Navigation Inset Bug**: Implemented a robust fix for inconsistent bottom padding across navigation modes. The keyboard now manually calculates the required ergonomic padding using `ViewCompat` to read window insets and falls back to the system's standard navigation bar height in gesture mode. This ensures the "same visual bottom area" is reserved on all devices.
- **Diagnostics**: Added comprehensive instrumentation logs to `NimbusKeyImeService` to monitor `WindowInsets`, device info, and navigation mode for future troubleshooting.
- **Language Pack Discovery**: Fixed a routing bug in the `language-packs` Edge Function that caused 404 errors in production Supabase environments.
