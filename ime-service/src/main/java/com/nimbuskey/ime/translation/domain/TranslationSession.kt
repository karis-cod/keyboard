package com.nimbuskey.ime.translation.domain

/**
 * A single, ongoing translation "conversation" tracked by
 * [TranslationRepository] — roughly, one period during which the
 * Translation Panel is open for a given language pair (SRS §5.6, PRD
 * §3.19).
 *
 * Deliberately immutable: every state transition (starting the session,
 * completing or failing a request against it) produces a new
 * [TranslationSession] value via `copy()` inside
 * [DefaultTranslationRepository] rather than mutating one in place — the
 * same "impossible states unrepresentable, no implicit mutation" rationale
 * already documented on [com.nimbuskey.ime.translation.core.TranslationResult]
 * and [com.nimbuskey.ime.translation.TranslationPanelUiState].
 *
 * Phase 3A scope: a session is purely an in-memory bookkeeping record
 * held by [DefaultTranslationRepository] — no persistence, no server
 * sync, and no actual translation-engine selection driven by [mode] yet
 * (see [TranslationMode]'s own doc).
 *
 * @property id A repository-generated, opaque, unique identifier for this
 * session (a random UUID string). Callers treat this as an opaque token —
 * nothing in the domain layer parses or derives meaning from its format.
 * @property sourceLanguageCode The source language code this session was
 * started with (e.g. `"en"`), matching
 * [com.nimbuskey.ime.language.Language.code].
 * @property targetLanguageCode The target language code this session was
 * started with (e.g. `"nl"`).
 * @property mode The translation pathway this session declares an intent
 * to use (see [TranslationMode]'s own doc for what is/isn't enforced yet).
 * @property source Where this session's source text is expected to come
 * from (see [TranslationSource]).
 * @property target Where this session's translated output is ultimately
 * destined (see [TranslationTarget]).
 * @property state The session's current, closed lifecycle position (see
 * [TranslationState]).
 * @property startedAt Wall-clock time (`System.currentTimeMillis()`) the
 * session was created, for future ordering/expiry logic — nothing in this
 * phase reads it yet.
 */
data class TranslationSession(
    val id: String,
    val sourceLanguageCode: String,
    val targetLanguageCode: String,
    val mode: TranslationMode,
    val source: TranslationSource,
    val target: TranslationTarget,
    val state: TranslationState,
    val startedAt: Long
)
