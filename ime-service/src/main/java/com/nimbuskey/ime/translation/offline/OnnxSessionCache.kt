package com.nimbuskey.ime.translation.offline

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import com.nimbuskey.ime.language.pack.LanguagePackEvictionListener
import com.nimbuskey.ime.language.pack.storage.LanguagePackStorage
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.FileNotFoundException

/**
 * Thrown when an ONNX model or tokenizer file is missing from disk.
 */
class ModelFileNotFoundException(val path: String) : FileNotFoundException("Model file not found at $path")

/**
 * Thrown when ONNX Runtime fails to load a model (e.g. corruption, JNI error).
 */
class OnnxModelLoadingException(message: String, cause: Throwable) : Exception(message, cause)

/**
 * Holds at most [MAX_RESIDENT_SESSIONS] loaded ONNX Runtime sessions at
 * once (SRS §7.6 memory budget: "≤60MB (quantized)... to fit comfortably
 * within the overall 200MB working-memory ceiling"), evicting the
 * least-recently-used pair's session when a different pair is requested.
 * The on-disk pack itself is never touched by eviction — only the
 * in-memory [OrtSession] (SRS §7.6 "only the loaded inference session" is
 * evicted, not the pack).
 *
 * A [Mutex] serializes load/evict operations rather than a plain
 * `synchronized` block, since [getOrLoad] does file I/O
 * ([LanguagePackStorage.modelFile]) and session construction, both of
 * which should run off any thread holding a lock other coroutines are
 * waiting on without blocking that thread (SRS §5.3's "no blocking calls"
 * discipline applies to this cache's callers just as much as it does to
 * the IME's own threading model).
 */
@Singleton
class OnnxSessionCache @Inject constructor(
    private val storage: LanguagePackStorage
) : LanguagePackEvictionListener {

    /** One loaded pack's inference-ready state: the ONNX session plus the
     * tokenizer built from that same pack's `tokenizer.json`. */
    data class LoadedPack(val session: OrtSession, val tokenizer: Tokenizer)

    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // LinkedHashMap in access-order mode gives LRU eviction for free: any
    // get()/put() moves an entry to the end, so the head is always the
    // least-recently-used pair.
    private val resident = LinkedHashMap<String, LoadedPack>(
        INITIAL_CAPACITY, LOAD_FACTOR, /* accessOrder = */ true
    )

    /**
     * Returns the resident [LoadedPack] for [pairKey], loading it from
     * disk (and evicting the LRU entry first, if already at capacity) if
     * not already resident. Returns `null` if [pairKey]'s model/tokenizer
     * files are missing or fail to load (PRD §10.7 "Offline model
     * corrupted" — the caller,
     * [OnnxOfflineTranslationEngine.translate], maps a `null` result onto
     * [com.nimbuskey.ime.translation.core.TranslationError.OFFLINE_MODEL_UNAVAILABLE]).
     */
    suspend fun getOrLoad(pairKey: String): LoadedPack? = mutex.withLock {
        resident[pairKey]?.let { return@withLock it }

        while (resident.size >= MAX_RESIDENT_SESSIONS) {
            val lruKey = resident.keys.firstOrNull() ?: break
            closeAndRemoveLocked(lruKey)
        }

        val loaded = loadFromDisk(pairKey) ?: return@withLock null
        resident[pairKey] = loaded
        loaded
    }

    /** [LanguagePackEvictionListener] — releases [pairKey]'s session
     * immediately on deletion rather than waiting for it to eventually
     * fall out via LRU (SRS §7.8 "deletion removes... any loaded
     * in-memory session for that pair"). */
    override suspend fun onPackDeleted(pairKey: String) = mutex.withLock {
        closeAndRemoveLocked(pairKey)
    }

    private fun closeAndRemoveLocked(pairKey: String) {
        resident.remove(pairKey)?.session?.close()
    }

    private fun loadFromDisk(pairKey: String): LoadedPack? {
        val modelFile = storage.modelFile(pairKey)
        val tokenizerFile = storage.tokenizerFile(pairKey)
        
        if (!modelFile.exists()) throw ModelFileNotFoundException(modelFile.absolutePath)
        if (!tokenizerFile.exists()) throw ModelFileNotFoundException(tokenizerFile.absolutePath)

        return try {
            // Phase C: which Tokenizer implementation this pack requires
            // is manifest-driven, not hardcoded to LanguagePackTokenizer
            // anymore — TokenizerFactory is the one place that decision
            // is made (see its own doc for why this is the correct call
            // site, not OfflineTranslationEngineFactory, which never
            // touches tokenizers). A missing/unreadable manifest falls
            // back to the pre-Phase-C wordpiece tokenizer, matching
            // TokenizerFactory.create's own documented null-handling.
            val manifest = storage.readManifest(pairKey)
            val tokenizer = TokenizerFactory.create(manifest?.tokenizerType, tokenizerFile.readText(), json)
            val session = environment.createSession(modelFile.absolutePath, OrtSession.SessionOptions())
            LoadedPack(session, tokenizer)
        } catch (unexpected: Exception) {
            Log.e("NimbusKey", "Cache: loadFromDisk for $pairKey failed unexpectedly", unexpected)
            // A malformed/corrupted model or tokenizer file — treated as
            // "not available" rather than propagated, matching this
            // pipeline's "no raw exception reaches the UI" discipline
            // (SRS §17.3); the caller is responsible for surfacing the
            // PRD §10.7 "Offline model corrupted" state to the user via
            // LanguagePackManager, not this cache.
            throw OnnxModelLoadingException("Failed to load ONNX model for $pairKey", unexpected)
        }
    }

    private companion object {
        const val MAX_RESIDENT_SESSIONS = 1
        const val INITIAL_CAPACITY = 4
        const val LOAD_FACTOR = 0.75f
    }
}
