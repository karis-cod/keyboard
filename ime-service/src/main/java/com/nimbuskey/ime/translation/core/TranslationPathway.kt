package com.nimbuskey.ime.translation.core

/**
 * Which side of the offline/online split a [TranslationEngine] serves
 * requests from (SRS §8.1 `TranslationProvider.pathway`, PRD §3.19
 * offline/online indicator).
 *
 * Phase 4.5 (Online Translation): this is the "additive to this
 * interface when a real offline/online engine — and a reason to choose
 * between them — exists" field [TranslationEngine]'s own doc already
 * anticipated. [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
 * uses it to order candidate engines deterministically (offline-first,
 * per PRD §5.5/§9.1 "local-first processing... preferred over sending
 * text off-device") rather than relying on the injected `Set`'s
 * unspecified iteration order, and to drive the Translation Panel's
 * offline/online indicator (SRS §6.8) from [TranslationResult.Success.engineId]
 * without the panel needing its own engine-id-to-pathway lookup table.
 */
enum class TranslationPathway {
    /** Served by an on-device model — no network call involved. */
    OFFLINE,

    /** Served by a network call to a self-hosted or third-party
     * translation backend (SRS §8). */
    ONLINE
}
