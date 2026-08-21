package com.nimbuskey.ime.translation.core

import android.util.Log
import com.nimbuskey.ime.translation.core.network.ConnectivityObserver
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Selects among every registered [TranslationEngine] by trying each
 * candidate that [TranslationEngine.supportsLanguagePair]s the requested
 * pair, in [TranslationEngine.pathway]-based order, and — as of Phase 4.5
 * — automatically moving on to the next candidate if one fails rather
 * than surfacing its failure immediately (SRS §8.1: "`TranslationSuggestionEngine`
 * selects a provider via an injected, ordered `List<TranslationProvider>`
 * rather than hardcoded if/else branching... adding a provider is a
 * DI-graph change, not a `translation-core` code change"; SRS §3.7/§6.6
 * Automatic Fallback Behavior).
 *
 * This class itself implements [TranslationEngine] rather than being a
 * separate concept [TranslationCoordinator] would need to know about —
 * [TranslationCoordinator]'s constructor still depends on a single
 * `TranslationEngine`, unchanged since Phase 2C-2A; only
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]'s
 * binding changes to point at this class instead of
 * [UnavailableTranslationEngine] directly, exactly matching that module's
 * own "a later phase swaps this single line" doc.
 *
 * **Ordering (Phase 4.5):** candidates are sorted offline-pathway-first
 * (PRD §5.5 "Primary pathway — offline, on-device models... default...
 * regardless of connectivity", PRD §9.1 "local-first processing...
 * preferred over sending text off-device"). This is deliberately computed
 * from [TranslationEngine.pathway] rather than trusted to the injected
 * `Set<TranslationEngine>`'s iteration order, which Dagger's multibinding
 * does not contractually guarantee to match `@IntoSet` declaration order
 * — relying on it would make offline-first selection an accident of the
 * current build rather than a guarantee. Within a pathway, relative order
 * still follows the `Set`'s natural iteration (today there is only ever
 * one real engine per pathway, so this does not yet matter; it will if a
 * second same-pathway provider — e.g. a future commercial online adapter,
 * SRS §8.9 — is ever added).
 *
 * **Fallback (Phase 4.5):** if the first matching candidate returns
 * [TranslationResult.Failure] (e.g. the on-device model for a downloaded
 * pack failed to load, or the online service is unreachable), the next
 * matching candidate is tried before giving up — this is what makes
 * "automatic, invisible to the user" fallback (PRD §3.7) actually true
 * for engine-level failures, not just for the "no engine matches this
 * pair at all" case Phase 3D already handled. The *last* failure
 * encountered is what's returned if every candidate fails, since it is
 * the most specific/recent diagnosis of why translation did not succeed.
 *
 * [engines] always includes [UnavailableTranslationEngine] as the final
 * entry (bound into the underlying `Set` alongside every real engine, see
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]) so an
 * unsupported pair — or every real engine failing — still resolves to a
 * well-defined [TranslationError.ENGINE_UNAVAILABLE]-shaped failure via
 * that engine's own `translate` when no real engine ever succeeded,
 * rather than this class needing special "no engine matched" handling of
 * its own. [supportsLanguagePair] deliberately excludes
 * [unavailableFallback] from that check, so it reports whether a *real*
 * engine supports the pair — [translate] is what always resolves to a
 * valid [TranslationResult] regardless, by falling back to
 * [unavailableFallback] when no real engine matches or every real match
 * failed.
 */
@Singleton
class CompositeTranslationEngine @Inject constructor(
    private val engines: Set<@JvmSuppressWildcards TranslationEngine>,
    private val connectivityObserver: ConnectivityObserver
) : TranslationEngine {

    override val engineId: String = "composite"

    override fun supportsLanguagePair(sourceLanguageCode: String, targetLanguageCode: String): Boolean =
        engines.any { it !== unavailableFallback && it.supportsLanguagePair(sourceLanguageCode, targetLanguageCode) }

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val candidates = engines
            .filter { it !== unavailableFallback }
            .filter { it.supportsLanguagePair(request.sourceLanguageCode, request.targetLanguageCode) }
            .sortedBy { engine -> if (engine.pathway == TranslationPathway.OFFLINE) 0 else 1 }

        if (candidates.isEmpty()) {
            return unavailableFallback?.translate(request)
                ?: TranslationResult.Failure(
                    request = request,
                    error = TranslationError.ENGINE_UNAVAILABLE,
                    message = "No translation engine is registered."
                )
        }

        var lastFailure: TranslationResult.Failure? = null
        for (engine in candidates) {
            // Fallback Policy Fix: If we are offline, don't even try ONLINE engines.
            // This avoids "Unable to resolve host" errors when we know they will fail.
            if (engine.pathway == TranslationPathway.ONLINE && !connectivityObserver.isOnline.value) {
                continue
            }

            when (val result = engine.translate(request)) {
                is TranslationResult.Success -> return result
                is TranslationResult.Failure -> {
                    Log.w("NimbusKey", "Composite: engine ${engine.engineId} failed: ${result.error} - ${result.message}")
                    lastFailure = result

                    // Phase 3 Fix: If an OFFLINE engine failed with a technical error 
                    // (not just "unsupported"), and we are offline, STOP and return 
                    // that failure. Don't fall back to an ONLINE engine that will 
                    // definitely fail or should not be used.
                    if (engine.pathway == TranslationPathway.OFFLINE && 
                        result.error == TranslationError.ENGINE_FAILURE &&
                        !connectivityObserver.isOnline.value) {
                        return result
                    }
                }
            }
        }

        // Every matching engine failed (SRS §6.6): report the most
        // specific/recent diagnosis rather than a generic
        // ENGINE_UNAVAILABLE, since at least one real engine did support
        // this pair and made a genuine attempt.
        return lastFailure
            ?: unavailableFallback?.translate(request)
            ?: TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_UNAVAILABLE,
                message = "No translation engine is registered."
            )
    }

    /** The one delegate guaranteed to accept (and gracefully fail) any
     * request, used both as the last-resort dispatch target and as the
     * thing [supportsLanguagePair]/[translate] deliberately exclude from
     * "does a *real* engine support this pair" checks. `null` only if
     * [UnavailableTranslationEngine] itself was somehow never bound into
     * [engines] (should not happen given
     * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]'s
     * multibinding), guarded above rather than assumed. */
    private val unavailableFallback: TranslationEngine? =
        engines.firstOrNull { it is UnavailableTranslationEngine }
}
