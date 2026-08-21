package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.language.SupportedLanguages
import com.nimbuskey.ime.language.pack.LanguagePack
import com.nimbuskey.ime.language.pack.LanguagePackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dynamic offline language registry (Phase 4.7.1: Offline Translation —
 * Infrastructure & Language Pack Management).
 *
 * Replaces the Phase 3B placeholder that hardcoded a single English<->Dutch
 * pair "for foundation testing" regardless of what the user had actually
 * downloaded — every method below now derives entirely from
 * [LanguagePackManager.packs] (the Room-backed single source of truth
 * already relied on for download/pause/resume/delete, SRS §1.3 "layered
 * isolation over shared mutable state"). A pair is "supported" here
 * exactly when a [LanguagePack.isUsable] pack for it exists: never a
 * static list. This means a newly downloaded pack — for *any* pair the
 * server catalogue offers, not just en<->nl — becomes usable by
 * [OnnxOfflineTranslationProvider.supportsLanguagePair] (and therefore
 * routable by [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s
 * offline-first selection) the moment its download finishes and verifies,
 * with no code change here (PRD §3.17 "Adding a language pair must not
 * require IME-layer code changes"; SRS §21.3). Deleting a pack removes it
 * from this registry on the very same [LanguagePackManager.packs]
 * emission that removed it from disk.
 *
 * **Why a background-collected snapshot instead of querying per call:**
 * every [LanguageRegistry] method is a plain synchronous call (interface
 * unchanged — see its own doc) because it's consumed synchronously from
 * [com.nimbuskey.ime.translation.core.TranslationEngine.supportsLanguagePair],
 * which [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]
 * calls outside of any suspend context before ever calling the suspend
 * `translate`. Widening that interface to `suspend` would touch every
 * implementation — offline *and* [com.nimbuskey.ime.translation.online.OnlineTranslationProvider]
 * — which is outside this phase's offline-only mandate. Instead, [scope]
 * (self-owned and process-lifetime, matching this class's own
 * `@Singleton` lifetime — [dagger.hilt.components.SingletonComponent] has
 * no `onCleared` hook to cancel a scope against, unlike a `ViewModel`)
 * continuously collects [LanguagePackManager.packs] into [usablePacks],
 * which every method below reads synchronously. Room's `Flow` emits
 * promptly on every row change, so this snapshot is current within a
 * negligible delay of the actual on-disk state — not eventually-consistent
 * in any way that matters for a keyboard's translation routing decision.
 *
 * Language *display names* are resolved via [SupportedLanguages.findByCode]
 * (the existing UI-facing catalogue) rather than duplicating a
 * code -> name table here; an unrecognized code (a server-catalogue
 * language not yet present in that placeholder list) falls back to the
 * raw code itself. This is purely cosmetic — [isPairSupported] and
 * [isLanguageSupported], the methods that actually gate translation
 * routing, never touch it.
 */
@Singleton
class DefaultLanguageRegistry @Inject constructor(
    private val languagePackManager: LanguagePackManager
) : LanguageRegistry {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Snapshot of every currently [LanguagePack.isUsable] pack, kept in
     * sync with [LanguagePackManager.packs]. Deliberately filtered here
     * (rather than exposing every pack regardless of state) since this
     * registry's whole purpose is answering "can the offline engine
     * actually serve this pair *right now*" — a queued/downloading/failed
     * pack cannot. */
    private val usablePacks = MutableStateFlow<List<LanguagePack>>(emptyList())

    init {
        // Phase 4.7.1 Fix: Perform an initial synchronous fetch to avoid 
        // the race condition where the first translation request arrives 
        // before the first Flow emission. Room local DB is fast enough 
        // for this one-time singleton initialization.
        runBlocking {
            val initialPacks = languagePackManager.getPacks()
            usablePacks.value = initialPacks.filter { it.isUsable }
        }

        scope.launch {
            languagePackManager.packs.collect { packs ->
                usablePacks.value = packs.filter { it.isUsable }
            }
        }
    }

    override fun getSupportedLanguages(): List<SupportedLanguage> =
        usablePacks.value
            .flatMap { pack -> listOf(pack.sourceLanguageCode, pack.targetLanguageCode) }
            .distinct()
            .map { code -> SupportedLanguage(code, displayName(code)) }

    override fun getSupportedPairs(): List<LanguagePair> =
        usablePacks.value.map { pack ->
            LanguagePair(
                SupportedLanguage(pack.sourceLanguageCode, displayName(pack.sourceLanguageCode)),
                SupportedLanguage(pack.targetLanguageCode, displayName(pack.targetLanguageCode))
            )
        }

    override fun isLanguageSupported(code: String): Boolean =
        usablePacks.value.any {
            it.sourceLanguageCode.equals(code, ignoreCase = true) ||
                it.targetLanguageCode.equals(code, ignoreCase = true)
        }

    override fun isPairSupported(sourceCode: String, targetCode: String): Boolean =
        usablePacks.value.any {
            it.sourceLanguageCode.equals(sourceCode, ignoreCase = true) &&
                it.targetLanguageCode.equals(targetCode, ignoreCase = true)
        }

    private fun displayName(code: String): String =
        SupportedLanguages.findByCode(code)?.englishName ?: code
}
