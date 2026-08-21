package com.nimbuskey.ime.translation.online

/**
 * A stable identifier for which backend an [OnlineTranslationProvider]
 * talks to (PRD §5.5 "provider-agnostic architecture", SRS §8.1/§8.9).
 *
 * Phase 4.5 scope: [NIMBUS_BACKEND] is the only value with a concrete,
 * wired request/response mapping in this codebase —
 * [HttpOnlineTranslationProvider] speaks the self-hosted `translate`
 * Supabase Edge Function contract (SRS §12.3), matching PRD §5.5's V1
 * decision ("No commercial provider is contracted or required for V1").
 * The remaining values are reserved identifiers an [OnlineProviderConfig]
 * can already be configured with — so the credential/config plumbing
 * never has to change shape later — but each would need its own adapter
 * class implementing [OnlineTranslationProvider] (a new request/response
 * mapping, since none of these commercial APIs share Nimbus's JSON
 * contract) before selecting it has any effect. This is the same
 * swap-ability model SRS §8.9 already describes for the online backend
 * generally: "a new adapter implementing the interface, plus a config/DI
 * change... no changes to `TranslationSuggestionEngine`."
 */
enum class TranslationApiProvider {
    /** NimbusKey's own self-hosted, open-source-backed inference service,
     * proxied through the `translate` Supabase Edge Function (SRS §8.2,
     * §3.1). The V1 default and the only implemented adapter. */
    NIMBUS_BACKEND,

    /** Reserved for a future Google Cloud Translation adapter (PRD §3.15
     * competitive landscape; not implemented in V1). */
    GOOGLE_CLOUD,

    /** Reserved for a future DeepL adapter (not implemented in V1). */
    DEEPL,

    /** Reserved for a future Microsoft Translator adapter (not
     * implemented in V1). */
    MICROSOFT_TRANSLATOR,

    /** Reserved for a future self-hosted LibreTranslate-compatible
     * adapter (not implemented in V1). */
    LIBRETRANSLATE,

    /** Reserved for any other REST JSON provider an operator configures
     * a base URL/credential for, without a dedicated enum entry. Not
     * implemented in V1 — see the class doc above. */
    CUSTOM
}
