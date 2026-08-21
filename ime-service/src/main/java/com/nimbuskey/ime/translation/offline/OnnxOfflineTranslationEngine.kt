package com.nimbuskey.ime.translation.offline

import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.nimbuskey.ime.language.pack.LanguagePackManager
import com.nimbuskey.ime.translation.core.TranslationError
import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * On-device offline [TranslationEngine] (Phase 3B — SRS §7 Offline
 * Translation Architecture, §8.1 `TranslationProvider`; PRD §6.1.6, §5.5
 * "Primary pathway — offline, on-device models").
 *
 * ## ONNX graph I/O contract (Engineering Decision)
 * SRS §4.2 leaves the offline model *family* unfixed pending Track B
 * evaluation, and correspondingly does not mandate a specific ONNX graph
 * input/output signature — real-world seq2seq ONNX exports vary widely
 * (encoder/decoder split, merged single-graph, with or without
 * KV-cache/`past_key_values` inputs) depending on the export tool and
 * model family ultimately chosen. Rather than guessing at an arbitrary
 * third-party export shape, this engine defines and depends on
 * NimbusKey's own single-graph contract for `model.onnx`, which the
 * Track B model-export pipeline is expected to produce:
 *
 * Inputs:
 * - `input_ids`: `int64[1, srcLen]` — source token ids (encoder input).
 * - `encoder_attention_mask`: `int64[1, srcLen]` — all `1`s (single-
 *   sequence, unpadded batch of 1; no padding mask logic needed at V1).
 * - `decoder_input_ids`: `int64[1, tgtLenSoFar]` — tokens generated so
 *   far, seeded with [Tokenizer.beginningOfSequenceId].
 *
 * Output:
 * - `logits`: `float32[1, tgtLenSoFar, vocabSize]` — next-token
 *   distribution at every decoder position; this engine reads only the
 *   final position's distribution each step.
 *
 * Decoding is greedy (argmax) and *not* KV-cache-accelerated: the full
 * decoder_input_ids sequence (and therefore the full graph) is re-run on
 * every generated token. This trades inference throughput for a
 * dramatically simpler, more auditable pipeline at V1 — acceptable per
 * the AI Development Guide's "avoid premature optimization," and bounded
 * by [Tokenizer.maxSequenceLength] so a pathological input cannot loop
 * unboundedly. TODO(post-3B performance pass): incremental/KV-cached
 * decoding if the SRS §9.2/§16 offline latency targets are not met by a
 * real selected model under this scheme — this is the documented,
 * intentional trade-off SRS §16's "target, not a guarantee" framing
 * exists to accommodate.
 */
@Singleton
class OnnxOfflineTranslationEngine @Inject constructor(
    private val sessionCache: OnnxSessionCache,
    private val languagePackManager: LanguagePackManager
) : OfflineTranslationEngine {

    override val engineId: String = "offline-onnx"

    // TranslationEngine.supportsLanguagePair is moved to the Provider layer (Phase 3D).
    // This low-level engine focuses purely on inference for a pair already 
    // verified by the factory.
    
    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val key = pairKey(request.sourceLanguageCode, request.targetLanguageCode)

        val loaded = try {
            sessionCache.getOrLoad(key)
        } catch (missing: ModelFileNotFoundException) {
            Log.e("NimbusKey", "Engine: Model file missing for $key, marking invalid", missing)
            languagePackManager.markInvalid(request.sourceLanguageCode, request.targetLanguageCode)
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = "Offline language pack for $key appears corrupted (missing files)."
            )
        } catch (loading: OnnxModelLoadingException) {
            Log.e("NimbusKey", "Engine: Model loading failed for $key, marking invalid", loading)
            languagePackManager.markInvalid(request.sourceLanguageCode, request.targetLanguageCode)
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = "Offline language pack for $key failed to load (corrupted model)."
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Exception) {
            Log.e("NimbusKey", "Engine: Unexpected error during load for $key", unexpected)
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = unexpected.message ?: "Offline inference failed for $key."
            )
        }

        if (loaded == null) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = "Offline language pack for $key failed to load."
            )
        }

        return try {
            val translatedText = withContext(Dispatchers.Default) {
                runGreedyDecode(loaded, request.sourceText)
            }
            TranslationResult.Success(
                request = request,
                translatedText = translatedText,
                engineId = engineId
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (unexpected: Exception) {
            Log.e("NimbusKey", "Engine: Inference failed for $key", unexpected)
            TranslationResult.Failure(
                request = request,
                error = TranslationError.ENGINE_FAILURE,
                message = unexpected.message ?: "Offline inference failed for $key."
            )
        }
    }

    private fun runGreedyDecode(loaded: OnnxSessionCache.LoadedPack, sourceText: String): String {
        val environment = OrtEnvironment.getEnvironment()
        val tokenizer = loaded.tokenizer

        val sourceIds = tokenizer.encode(sourceText)
            .take(tokenizer.maxSequenceLength - 1)
            .toMutableList()
            .apply { add(tokenizer.endOfSequenceId) }

        val decoderIds = mutableListOf(tokenizer.beginningOfSequenceId)
        val maxNewTokens = tokenizer.maxSequenceLength

        OnnxTensor.createTensor(environment, arrayOf(sourceIds.map { it.toLong() }.toLongArray())).use { inputIdsTensor ->
            OnnxTensor.createTensor(
                environment,
                arrayOf(LongArray(sourceIds.size) { 1L })
            ).use { attentionMaskTensor ->

                var stepsTaken = 0
                while (stepsTaken < maxNewTokens) {
                    stepsTaken++
                    val decoderIdsLongArray = decoderIds.map { it.toLong() }.toLongArray()
                    val nextTokenId = OnnxTensor.createTensor(environment, arrayOf(decoderIdsLongArray)).use { decoderInputTensor ->
                        loaded.session.run(
                            mapOf(
                                INPUT_IDS to inputIdsTensor,
                                ENCODER_ATTENTION_MASK to attentionMaskTensor,
                                DECODER_INPUT_IDS to decoderInputTensor
                            )
                        ).use { result ->
                            argmaxNextToken(result.get(LOGITS_OUTPUT).get().value)
                        }
                    }

                    if (nextTokenId == tokenizer.endOfSequenceId) break
                    decoderIds.add(nextTokenId)
                }
            }
        }

        return tokenizer.decode(decoderIds.toIntArray())
    }

    /** [logitsValue] is the raw nested-array `.value` of the `logits`
     * output tensor, shaped `[1, tgtLenSoFar, vocabSize]` per this
     * engine's documented I/O contract. Returns the argmax vocabulary id
     * at the final decoder position. */
    @Suppress("UNCHECKED_CAST")
    private fun argmaxNextToken(logitsValue: Any): Int {
        val batch = logitsValue as Array<Array<FloatArray>>
        val lastPositionLogits = batch[0].last()
        var bestId = 0
        var bestScore = Float.NEGATIVE_INFINITY
        for (id in lastPositionLogits.indices) {
            val score = lastPositionLogits[id]
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return bestId
    }

    override fun close() {
        // Native ONNX sessions and environments are managed by OnnxSessionCache 
        // in Phase 3D, which is scoped to the process. Individual engine 
        // instances from the factory can use this hook for additional 
        // per-request cleanup if needed.
    }

    private fun pairKey(sourceLanguageCode: String, targetLanguageCode: String) =
        "$sourceLanguageCode-$targetLanguageCode"

    private companion object {
        const val INPUT_IDS = "input_ids"
        const val ENCODER_ATTENTION_MASK = "encoder_attention_mask"
        const val DECODER_INPUT_IDS = "decoder_input_ids"
        const val LOGITS_OUTPUT = "logits"
    }
}
