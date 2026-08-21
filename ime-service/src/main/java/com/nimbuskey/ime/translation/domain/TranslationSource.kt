package com.nimbuskey.ime.translation.domain

/**
 * How the source text for a [TranslationSession] entered the translation
 * pipeline (PRD §3.19 Translation Panel — Source text panel / Paste
 * button / Voice input button).
 *
 * Deliberately distinct from [com.nimbuskey.ime.language.Language]: this
 * describes the *origin* of the text being translated, not which language
 * it's in. Carried on [TranslationSession] now so a future analytics hook
 * (PRD §6.2.7) or per-origin handling (e.g. PRD §3.19's "Selection
 * handling" guidance that pasted text is treated differently from typed
 * text) has a stable field to key off, without a later model change.
 */
enum class TranslationSource {

    /** Text entered character-by-character into the panel's editable
     * source card as the user typed (the Phase 2C-2B default path,
     * [com.nimbuskey.ime.translation.TranslationPanelAction.UpdateInputText]). */
    TYPED,

    /** Text placed into the source card via the panel's Paste button (PRD
     * §3.19 "Paste button"). Not yet wired to any UI action in this
     * phase — [com.nimbuskey.ime.translation.domain.TranslationRepository.startSession]
     * defaults to [TYPED]. */
    PASTED,

    /** Text produced by voice dictation feeding the source card (PRD
     * §3.19 "Voice input button", full pipeline deferred to P1 per PRD
     * §6.2.3). Not implemented in this phase; reserved for that future
     * integration. */
    VOICE_INPUT
}
