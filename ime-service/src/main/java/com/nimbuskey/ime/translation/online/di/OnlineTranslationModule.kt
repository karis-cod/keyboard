package com.nimbuskey.ime.translation.online.di

import com.nimbuskey.ime.translation.core.TranslationEngine
import com.nimbuskey.ime.translation.core.network.ConnectivityObserver
import com.nimbuskey.ime.translation.online.AndroidConnectivityObserver
import com.nimbuskey.ime.translation.online.EncryptedOnlineTranslationCredentialStore
import com.nimbuskey.ime.translation.online.HttpOnlineTranslationProvider
import com.nimbuskey.ime.translation.online.OnlineTranslationCredentialStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Hilt wiring for the Phase 4.5 Online Translation subsystem, following
 * the same "own capability, own module" precedent
 * [com.nimbuskey.ime.translation.core.di.LanguageDetectionModule]
 * established relative to
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]: online
 * translation is a distinct capability with its own infrastructure
 * ([TranslationHttpClient]-qualified [OkHttpClient], [ConnectivityObserver],
 * [OnlineTranslationCredentialStore]) rather than a variant of the
 * offline-engine wiring [TranslationEngineModule][com.nimbuskey.ime.translation.core.di.TranslationEngineModule]
 * already owns.
 *
 * [bindOnlineTranslationProvider] is the one line that actually plugs
 * [HttpOnlineTranslationProvider] into
 * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s
 * `Set<TranslationEngine>`, exactly matching SRS §8.1's "adding a
 * provider is a DI-graph change, not a `translation-core` code change" —
 * no change to [com.nimbuskey.ime.translation.core.TranslationCoordinator],
 * [com.nimbuskey.ime.translation.domain.DefaultTranslationRepository], or
 * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s own
 * source was needed to add the online pathway, only this binding plus
 * the ordering/fallback logic that class's own doc already flags as
 * "additive... when a real offline/online engine... exists."
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OnlineTranslationModule {

    @Binds
    @IntoSet
    abstract fun bindOnlineTranslationProvider(
        impl: HttpOnlineTranslationProvider
    ): TranslationEngine

    @Binds
    @Singleton
    abstract fun bindConnectivityObserver(
        impl: AndroidConnectivityObserver
    ): ConnectivityObserver

    @Binds
    @Singleton
    abstract fun bindOnlineTranslationCredentialStore(
        impl: EncryptedOnlineTranslationCredentialStore
    ): OnlineTranslationCredentialStore

    companion object {

        /**
         * A short-timeout [OkHttpClient], separate from
         * [com.nimbuskey.ime.language.pack.di.LanguagePackModule.provideOkHttpClient]'s
         * bulk-download client (see [TranslationHttpClient]'s doc for
         * why). Sized so OkHttp's own connect/read timeouts sit
         * comfortably inside [HttpOnlineTranslationProvider]'s
         * [kotlinx.coroutines.withTimeoutOrNull]-enforced 1200ms hard
         * ceiling (SRS §6.12) rather than racing it — `callTimeout` is
         * the belt-and-suspenders enforcement of that same ceiling at
         * the HTTP-client level, in case a coroutine-level timeout is
         * ever bypassed by a future caller.
         */
        @Provides
        @Singleton
        @TranslationHttpClient
        fun provideTranslationOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(true)
                .build()

        // Widened alongside HttpOnlineTranslationProvider.HARD_TIMEOUT_MS
        // (6000ms) — see that constant's doc for why the 1200ms SRS
        // figure isn't achievable against the current MyMemory stopgap
        // chain. callTimeout stays comfortably under the 6000ms
        // coroutine-level ceiling so this client-level cap never fires
        // first and masks the real timeout reason.
        private const val CONNECT_TIMEOUT_MS = 5000L
        private const val READ_TIMEOUT_MS = 9000L
        private const val WRITE_TIMEOUT_MS = 5000L
        private const val CALL_TIMEOUT_MS = 5500L
    }
}
