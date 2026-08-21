package com.nimbuskey.ime.language

/**
 * A single language NimbusKey can offer as a translation source or target
 * (PRD §3.17 Language Strategy).
 *
 * [code] is the language's identifying tag (e.g. "en", "nl") — kept as a
 * plain [String] rather than a locale/BCP-47 type at this phase, since
 * nothing yet needs locale-aware behavior beyond display and equality (AI
 * Development Guide: "Avoid unnecessary abstractions").
 *
 * [isRtl] is carried now (default `false`) even though no RTL language
 * ships in the Phase 2B-1 sample set, so the eventual Translation Panel
 * layout work (PRD §3.17 "Right-to-left (RTL) languages... supported...
 * once those pairs are added") has a field to key off without a later
 * model change.
 */
data class Language(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val isRtl: Boolean = false
)
