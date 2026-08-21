package com.nimbuskey.ime.translation.core

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory, in-session LRU cache of completed translation results (SRS
 * §6.7 Translation Caching, PRD §6.2.6 Translation Cache), keyed by
 * [Key] — the normalized source text plus the exact source/target
 * language pair.
 *
 * This is a *translation-result* cache: it remembers what a phrase
 * translated to, so an identical or incrementally-repeated phrase can be
 * served without a new [TranslationEngine] dispatch (SRS §6.7 "serves
 * repeated/incremental substrings without a new provider call"). It is
 * deliberately a separate class from
 * [com.nimbuskey.ime.translation.offline.OnnxSessionCache], which caches
 * loaded ONNX inference *sessions* (a model-loading/memory-residency
 * concern, SRS §7.6) — those are two different questions ("is this
 * model resident in memory" vs. "have we already translated this exact
 * phrase") with two different eviction policies and two different
 * lifetimes, kept apart per the AI Development Guide's "clearly
 * separated responsibilities." Nothing in this class touches ONNX types,
 * model files, or [com.nimbuskey.ime.language.pack.LanguagePackEvictionListener],
 * and nothing in `OnnxSessionCache` touches translated text.
 *
 * Bounded to [MAX_ENTRIES] (SRS §6.7 "~500 entries per active session")
 * via a [LinkedHashMap] in access-order mode, giving LRU eviction the
 * same way [com.nimbuskey.ime.translation.offline.OnnxSessionCache]
 * already does for sessions. Entries are never persisted to disk — this
 * cache is in-session-memory only (SRS §6.7 "in-session only in V1...
 * explicitly not persisted to disk", matching PRD §10.2's Translation
 * Cache exclusion "beyond minimal in-session caching") — and every entry
 * is discarded via [clear] whenever the [com.nimbuskey.ime.translation.domain.TranslationSession]
 * that populated it ends, mirroring SRS §6.7's "evicted on field switch"
 * (see [com.nimbuskey.ime.translation.domain.DefaultTranslationRepository.endSession]).
 *
 * A [Mutex] serializes reads/writes rather than a plain `synchronized`
 * block or a thread-unsafe [LinkedHashMap], for the same reason
 * [com.nimbuskey.ime.translation.offline.OnnxSessionCache] uses one:
 * callers reach this cache from suspend functions on the translation
 * pipeline's dispatcher (SRS §5.3), and a blocking lock would risk
 * stalling a coroutine another caller is waiting on.
 */
@Singleton
class TranslationResultCache @Inject constructor() {

    /**
     * Cache key: the normalized source text plus the exact (case-
     * sensitive) source/target language pair. Two requests for the same
     * text but a different language pair never collide, since they are
     * genuinely different translations.
     */
    data class Key(
        val normalizedSourceText: String,
        val sourceLanguageCode: String,
        val targetLanguageCode: String
    )

    /** A cached completed translation — just enough to reconstruct a
     * [TranslationResult.Success] on a cache hit without re-dispatching
     * to a [TranslationEngine]. */
    data class Entry(val translatedText: String, val engineId: String)

    private val mutex = Mutex()

    // Access-order LinkedHashMap: every get()/put() moves the touched
    // entry to the end, so the head is always the least-recently-used
    // one — identical eviction strategy to OnnxSessionCache, applied to
    // translated text instead of loaded model sessions.
    private val entries = LinkedHashMap<Key, Entry>(
        INITIAL_CAPACITY, LOAD_FACTOR, /* accessOrder = */ true
    )

    /**
     * Builds the [Key] for translating [sourceText] from
     * [sourceLanguageCode] to [targetLanguageCode]. Normalization is
     * deliberately conservative — leading/trailing whitespace is trimmed
     * and internal runs of whitespace are collapsed to a single space,
     * but case is preserved untouched — so this cache can never itself
     * alter what a request means (PRD §3.21 translation quality standards
     * apply to what the engine returns, and this cache must not become a
     * second, silent source of meaning-changing normalization): two
     * requests differing only in incidental whitespace share an entry,
     * but two requests differing in case remain distinct, since
     * capitalization (e.g. a proper noun, or sentence-initial casing) can
     * carry meaning a translation engine may treat differently.
     */
    fun keyFor(
        sourceText: String,
        sourceLanguageCode: String,
        targetLanguageCode: String
    ): Key = Key(
        normalizedSourceText = sourceText.trim().replace(WHITESPACE_REGEX, " "),
        sourceLanguageCode = sourceLanguageCode,
        targetLanguageCode = targetLanguageCode
    )

    /** Returns the cached [Entry] for [key], or `null` on a cache miss. A
     * hit moves [key] to most-recently-used, per the access-order
     * eviction policy above. */
    suspend fun get(key: Key): Entry? = mutex.withLock { entries[key] }

    /**
     * Write-through: records [entry] for [key] immediately after a
     * successful [TranslationEngine] call, evicting the least-recently-
     * used entry first if already at [MAX_ENTRIES] capacity. Never called
     * speculatively or off the success path — a cache hit is meant to be
     * a substitute for the engine call it would otherwise cost, not a
     * delayed side effect of one that might not have happened yet.
     */
    suspend fun put(key: Key, entry: Entry) = mutex.withLock {
        // Remove-then-reinsert (rather than a plain overwrite) so an
        // update to an existing key also refreshes its recency, exactly
        // like a get() would.
        entries.remove(key)
        if (entries.size >= MAX_ENTRIES) {
            entries.keys.firstOrNull()?.let { lruKey -> entries.remove(lruKey) }
        }
        entries[key] = entry
    }

    /**
     * Discards every cached entry (SRS §6.7 "evicted on field switch").
     * Called by [com.nimbuskey.ime.translation.domain.DefaultTranslationRepository]
     * when the session that populated this cache ends, since a cached
     * translation from one conversation/field carries no guaranteed
     * relevance to the next one the user switches to.
     */
    suspend fun clear() = mutex.withLock { entries.clear() }

    private companion object {
        const val MAX_ENTRIES = 500
        const val INITIAL_CAPACITY = 32
        const val LOAD_FACTOR = 0.75f
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
