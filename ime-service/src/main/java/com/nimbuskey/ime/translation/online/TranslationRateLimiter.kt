package com.nimbuskey.ime.translation.online

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Client-side rate-limiting preparation for [HttpOnlineTranslationProvider]
 * (Phase 4.5 Implementation Goals: "rate limiting preparation"; SRS
 * §12.3's server-side `300/min per device` limit on `POST /v1/translate`
 * is the authoritative limit — this class exists so a misbehaving local
 * loop (e.g. a debounce regression) is caught client-side, cheaply,
 * before ever reaching the network, rather than relying solely on the
 * server to reject it after a round trip).
 *
 * A simple fixed-window counter, not a full token bucket: SRS §6.2's
 * 120ms debounce already bounds how often a well-behaved caller can
 * trigger a request in the first place, so this only needs to catch
 * genuinely abnormal call rates, not shape normal traffic smoothly. A
 * [Mutex] guards the window state for the same reason
 * [com.nimbuskey.ime.translation.core.TranslationResultCache] uses one:
 * callers reach this from suspend functions on the translation pipeline's
 * dispatcher (SRS §5.3), and a blocking lock would risk stalling another
 * coroutine.
 */
@Singleton
class TranslationRateLimiter @Inject constructor() {

    private val mutex = Mutex()
    private var windowStartMs = 0L
    private var countInWindow = 0

    /**
     * Returns `true` if a request may proceed right now (and records it
     * against the current window), or `false` if [maxRequestsPerWindow]
     * has already been reached for [windowMs] — the caller should treat
     * `false` as [com.nimbuskey.ime.translation.core.TranslationError.RATE_LIMITED],
     * never as a reason to block/wait, keeping this call non-suspending
     * from the caller's perspective beyond the mutex hop.
     */
    suspend fun tryAcquire(): Boolean = mutex.withLock {
        val now = System.currentTimeMillis()
        if (now - windowStartMs >= WINDOW_MS) {
            windowStartMs = now
            countInWindow = 0
        }
        if (countInWindow >= MAX_REQUESTS_PER_WINDOW) {
            false
        } else {
            countInWindow += 1
            true
        }
    }

    private companion object {
        /** Well under SRS §12.3's server-side 300/min — this is a local
         * sanity ceiling, not an attempt to use the full server budget. */
        const val MAX_REQUESTS_PER_WINDOW = 60
        const val WINDOW_MS = 60_000L
    }
}
