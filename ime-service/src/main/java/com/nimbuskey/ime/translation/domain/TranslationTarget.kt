package com.nimbuskey.ime.translation.domain

/**
 * Where a [TranslationSession]'s translated output is ultimately destined
 * (PRD §3.19 Translation Panel — Translated text panel / Copy button;
 * §3.20 Translation Insertion).
 *
 * Carried on [TranslationSession] as a declared intent, not an
 * after-the-fact record — it describes what the session is *for*, so a
 * future component (e.g. a per-destination confirmation step) can branch
 * on it without inferring intent from which button was last pressed.
 */
enum class TranslationTarget {

    /** The translated text is only being reviewed in the Translation
     * Panel itself (PRD §3.19 "Translated text panel") — the
     * Phase 2C-2B / Phase 3A default before the user takes any further
     * action. */
    TRANSLATION_PANEL,

    /** The translated text is confirmed for simulated-typing insertion
     * into the active app's input field (PRD §3.20; SRS §6.10). */
    ACTIVE_INPUT_FIELD,

    /** The translated text is copied to the system clipboard via the
     * panel's Copy button (PRD §3.19 "Copy button... for the rare case a
     * user wants to move it outside the active field manually"). */
    CLIPBOARD
}
