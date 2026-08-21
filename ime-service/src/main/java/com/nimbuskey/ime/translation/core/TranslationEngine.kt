package com.nimbuskey.ime.translation.core

/**
 * Provider-agnostic contract every translation backend implements — the
 * on-device offline engine (SRS §7, Phase 3), the self-hosted online
 * engine (SRS §8, Phase 4), and this phase's [UnavailableTranslationEngine]
 * placeholder all satisfy the same interface, so [TranslationCoordinator]
 * (and, later, a provider-selection layer choosing between several
 * registered engines) never needs to know which concrete engine it is
 * driving (SRS §8.1 `TranslationProvider`, PRD §5.5 "without requiring a
 * re-architecture").
 *
 * Deliberately minimal through Phase 4.4: no pathway/latency-estimate
 * metadata was added (SRS §8.1's `pathway` and `estimatedLatencyMs`
 * fields), since only one real engine existed and there was no
 * provider-selection logic that would consume them (AI Development
 * Guide: "Avoid unnecessary abstractions... not speculatively
 * elsewhere"). [pathway] is that first additive field, added now that a
 * real offline engine and a real online engine — and a genuine reason to
 * choose between them (SRS §6.6 Fallback Logic) — both exist (Phase 4.5).
 * `estimatedLatencyMs` remains unadded: nothing yet consumes it.
 */
interface TranslationEngine {

    /**
     * A short, stable identifier for this engine implementation (e.g.
     * `"offline-onnx-provider"`, `"online-http"`), surfaced on
     * [TranslationResult.Success.engineId] so a caller can tell which
     * engine actually served a given request.
     */
    val engineId: String

    /**
     * Which side of the offline/online split this engine serves (SRS
     * §8.1). Defaults to [TranslationPathway.OFFLINE] so every
     * pre-Phase-4.5 implementation ([com.nimbuskey.ime.translation.offline.OfflineTranslationProvider]
     * and its concrete implementations, [UnavailableTranslationEngine])
     * keeps compiling and behaving identically without modification —
     * only a genuinely network-backed engine
     * ([com.nimbuskey.ime.translation.online.OnlineTranslationProvider])
     * needs to override this.
     */
    val pathway: TranslationPathway
        get() = TranslationPathway.OFFLINE

    /**
     * Whether this engine can currently serve the given
     * `sourceLanguageCode` -> `targetLanguageCode` pair. Checked by
     * [TranslationCoordinator] before [translate] is called, so an engine
     * never receives a request for a pair it cannot handle.
     */
    fun supportsLanguagePair(sourceLanguageCode: String, targetLanguageCode: String): Boolean

    /**
     * Produces a [TranslationResult] for [request]. Implementations
     * should prefer returning [TranslationResult.Failure] over throwing
     * for expected/recoverable failure modes; [TranslationCoordinator]
     * additionally guards every call so an unexpected thrown exception is
     * still converted into a graceful [TranslationResult.Failure] rather
     * than propagating to the caller (SRS §17.3).
     */
    suspend fun translate(request: TranslationRequest): TranslationResult
}
