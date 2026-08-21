package com.nimbuskey.ime.translation.offline

import com.nimbuskey.ime.translation.core.TranslationError
import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real implementation of [OfflineTranslationProvider] using the ONNX engine (Phase 3D).
 * 
 * Coordinates between high-level service requests and low-level engine execution.
 */
@Singleton
class OnnxOfflineTranslationProvider @Inject constructor(
    override val registry: LanguageRegistry,
    override val loader: ModelLoader,
    private val engineFactory: OfflineTranslationEngineFactory
) : OfflineTranslationProvider {

    override val engineId: String = "offline-onnx-provider"

    override fun supportsLanguagePair(sourceLanguageCode: String, targetLanguageCode: String): Boolean =
        registry.isPairSupported(sourceLanguageCode, targetLanguageCode)

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        if (!supportsLanguagePair(request.sourceLanguageCode, request.targetLanguageCode)) {
            return TranslationResult.Failure(
                request = request,
                error = TranslationError.UNSUPPORTED_LANGUAGE_PAIR,
                message = "Offline pair ${request.sourceLanguageCode} -> ${request.targetLanguageCode} not supported."
            )
        }

        return withContext(Dispatchers.Default) {
            try {
                // Phase 3D: Translation timeout handling (9)
                withTimeout(TRANSLATION_TIMEOUT_MS) {
                    val engine = engineFactory.getEngine(
                        request.sourceLanguageCode, 
                        request.targetLanguageCode
                    )

                    if (engine == null) {
                        // Phase 3B fix: previously this returned a fake
                        // TranslationResult.Success wrapping the untranslated
                        // source text in a "[Offline Placeholder]" prefix.
                        // Because that counted as a *successful* result, the
                        // Translation Panel had no way to distinguish "the
                        // real translation" from "there is no engine yet" —
                        // the panel just kept re-displaying that fake string
                        // forever, which is what read as translation "never
                        // progressing" beyond a placeholder. Reporting a real
                        // Failure here lets the panel show a clear, specific
                        // explanation instead (SRS §17.3 "no raw exception...
                        // is ever rendered" — this is the catalogued, honest
                        // failure case for it).
                        return@withTimeout TranslationResult.Failure(
                            request = request,
                            error = TranslationError.ENGINE_UNAVAILABLE,
                            message = "Offline translation isn't available yet for " +
                                "${request.sourceLanguageCode} -> ${request.targetLanguageCode}. " +
                                "Download this language pack in Settings, or connect to the " +
                                "internet once online translation is available."
                        )
                    }

                    // Phase 3D: Translation execution (6) and Thread-safe execution (11)
                    engine.translate(request)
                }
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                TranslationResult.Failure(
                    request = request,
                    error = TranslationError.ENGINE_FAILURE,
                    message = "Offline translation timed out after ${TRANSLATION_TIMEOUT_MS}ms."
                )
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                // Phase 3D: Translation cancellation (10)
                throw cancellation
            } catch (unexpected: Throwable) {
                // Phase 3D: Error handling (8)
                // Bug fix (process-death crash reproduced on both offline
                // and online paths): this previously caught only
                // `Exception`, not `Throwable`. `Error`-family throwables
                // (e.g. OutOfMemoryError, UnsatisfiedLinkError,
                // NoClassDefFoundError — all realistic failure modes for
                // an on-device ONNX Runtime inference session) are NOT
                // subclasses of Exception, so they passed straight
                // through this guard uncaught, contradicting this
                // provider's own doc/contract ("every failure path here
                // resolves to a caught Failure"). Widened to Throwable so
                // that contract actually holds; CancellationException is
                // still re-thrown above, unaffected by this change.
                TranslationResult.Failure(
                    request = request,
                    error = TranslationError.ENGINE_FAILURE,
                    message = unexpected.message ?: "Unexpected error during offline translation."
                )
            }
        }
    }

    private companion object {
        /**
         * Maximum time allowed for an offline translation request before 
         * cancelling (SRS §16 target: <500ms; generous 8s timeout for V1 
         * to accommodate slow cold-starts).
         */
        const val TRANSLATION_TIMEOUT_MS = 8000L
    }
}
