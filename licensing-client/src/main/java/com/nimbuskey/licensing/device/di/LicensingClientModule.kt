package com.nimbuskey.licensing.device.di

import com.nimbuskey.licensing.device.DefaultDeviceRegistrationRepository
import com.nimbuskey.licensing.device.DefaultDeviceStatusRepository
import com.nimbuskey.licensing.device.DeviceIdentityStore
import com.nimbuskey.licensing.device.DeviceRegistrationRepository
import com.nimbuskey.licensing.device.DeviceStatusRepository
import com.nimbuskey.licensing.device.EncryptedDeviceIdentityStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Hilt wiring for the Phase 5 `licensing-client` module's device
 * registration slice (SRS §9.4 step 1). Follows the same "own capability,
 * own module, own `@Provides` for anything Hilt can't construct via
 * `@Inject` alone" precedent as `ime-service`'s `LanguagePackModule`/
 * `OnlineTranslationModule`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class LicensingClientModule {

    // `internal` on both functions below (not the default `public`) is
    // required, not stylistic: EncryptedDeviceIdentityStore,
    // DeviceIdentityStore, and DefaultDeviceRegistrationRepository are all
    // `internal`-visibility types (deliberately not exposed outside this
    // module — only DeviceRegistrationRepository, injected by :app, is
    // public). A `public` @Binds function cannot legally take or return an
    // `internal` type in Kotlin ("public function exposes its internal
    // parameter/return type"). Marking these functions `internal` is safe
    // for Hilt: the generated Dagger factory code for a module is compiled
    // as part of the same Gradle module (:licensing-client) that declares
    // it, so it can see `internal` members of that module fine — only
    // :app's own code would be unable to call these directly, and it never
    // needs to; it only ever depends on the public DeviceRegistrationRepository
    // interface.
    @Binds
    @Singleton
    internal abstract fun bindDeviceIdentityStore(
        impl: EncryptedDeviceIdentityStore
    ): DeviceIdentityStore

    @Binds
    @Singleton
    internal abstract fun bindDeviceRegistrationRepository(
        impl: DefaultDeviceRegistrationRepository
    ): DeviceRegistrationRepository

    @Binds
    @Singleton
    internal abstract fun bindDeviceStatusRepository(
        impl: DefaultDeviceStatusRepository
    ): DeviceStatusRepository

    companion object {

        /**
         * A dedicated [OkHttpClient] for this module rather than sharing
         * `ime-service`'s instance — `licensing-client` has no dependency
         * on `:ime-service` (SRS §3.2 module boundaries: licensing is its
         * own component), so it provisions its own client the same way
         * `ime-service`'s own `LanguagePackModule`/`OnlineTranslationModule`
         * each provision theirs. Registration is a single, one-time,
         * non-latency-critical call (unlike SRS §6.12's translation
         * timeouts), so timeouts here are sized like `LanguagePackModule`'s
         * bulk-transfer client, not `TranslationHttpClient`'s tight ones.
         */
        @Provides
        @Singleton
        @LicensingHttpClient
        fun provideOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()

        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 30L
        private const val WRITE_TIMEOUT_SECONDS = 30L
    }
}
