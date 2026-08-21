# NimbusKey

An Android translation keyboard (IME) with real-time in-line translation,
offline/online fallback, and enterprise device-licensing controls.

**Status:** Phase 2A — Translation Panel foundation complete (roadmap
Phase 2: UX). Builds on Phase 1C's keyboard foundation (standard QWERTY
typing, Alphabet/Numbers/Symbols layer switching, haptic/sound feedback,
key preview popup, Settings). Phase 2A adds the Translation Panel's
architecture and Compose UI as an independent, MVVM-structured region
docked above the keyboard: open/close and expand/collapse behavior, a
`TranslationPanelViewModel` with UI state and one-off event classes, and
placeholder Empty/Loading/Placeholder-suggestion content states. No actual
translation, AI models, language selection, or network calls ship yet —
those remain Phase 2B+ and later.

## Source of Truth

This repository is implemented strictly against:

1. `NimbusKey_PRD_v2_1.md` — Product Requirements Document
2. `NimbusKey_SRS_v1_1.md` — Software Requirements Specification
3. `NimbusKey_Engineering_Implementation_Roadmap.docx`
4. UI/UX Design System *(pending — not yet supplied)*
5. `NimbusKey_AI_Development_Guide.docx`

Development proceeds one Engineering Implementation Roadmap phase at a time.
See the roadmap document for phase sequencing (Foundation → Keyboard → UX →
Offline Translation → Online Translation → Licensing → Admin Dashboard →
Security → Testing & Beta).

## Module Structure

| Module | Purpose | Introduced |
|---|---|---|
| `app` | Android application shell, Hilt DI root | Phase 0 |
| `core-designsystem` | Material 3 theme (baseline; pending real Design System doc) | Phase 0 |
| `ime-service` | Custom `InputMethodService` keyboard | Phase 1 |
| `translation-core` | Translation orchestration, debounce, caching | Phase 3/4 |
| `offline-provider` | On-device ONNX inference | Phase 3 |
| `online-provider` | Self-hosted online translation client | Phase 4 |
| `licensing-client` | Device registration, authorization state | Phase 5 |

## Local Setup

### Android

1. Android Studio (current stable), JDK 17.
2. Open the project root, let Gradle sync.
3. Run the `app` configuration on an emulator/device running Android 10+ (API 29+).

### Supabase (backend)

1. Install the Supabase CLI.
2. From the repo root: `supabase start` (spins up local Postgres, Auth, Storage, Edge Functions).
3. Migrations live in `supabase/migrations/`; apply with `supabase db reset` locally.

## Contributing

See `NimbusKey_AI_Development_Guide.docx` for coding conventions. In short:
generate complete, production-ready files; do not rewrite unrelated files;
one roadmap phase at a time.
