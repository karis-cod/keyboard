package com.nimbuskey.ime.translation.domain

/**
 * The translation pathway a [TranslationSession] is operating under (PRD
 * §3.5–§3.7, SRS §6.4 Offline Detection / §6.5 Online Detection / §6.6
 * Fallback Logic).
 *
 * Phase 3A scope: this is a domain-layer classification only — no offline
 * model (SRS §7, Phase 3B) or online service (SRS §8, Phase 4) exists yet
 * to actually honor [OFFLINE] or [ONLINE] as a routing instruction.
 * [DefaultTranslationRepository] records whichever value a caller supplies
 * when starting a session; it does not yet interpret it. [AUTOMATIC] is
 * the domain-layer default, matching the product's default behavior (PRD
 * §3.7 "fully automatic and invisible to the user").
 */
enum class TranslationMode {

    /** Route translation requests to the on-device model pathway only
     * (SRS §7). Not yet enforced by any component in this phase. */
    OFFLINE,

    /** Route translation requests to the self-hosted online pathway only
     * (SRS §8). Not yet enforced by any component in this phase. */
    ONLINE,

    /** Let the (future) fallback logic choose between [OFFLINE] and
     * [ONLINE] based on connectivity and downloaded language packs (PRD
     * §3.7, SRS §6.6). The domain-layer default. */
    AUTOMATIC
}
