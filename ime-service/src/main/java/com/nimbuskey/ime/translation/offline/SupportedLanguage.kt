package com.nimbuskey.ime.translation.offline

/**
 * Metadata for a language supported by the offline translation infrastructure (Phase 3B).
 *
 * @property code The ISO language code (e.g., "en", "nl").
 * @property name The human-readable name of the language.
 */
data class SupportedLanguage(
    val code: String,
    val name: String
)
