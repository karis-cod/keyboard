package com.nimbuskey.ime.language.pack.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.nimbuskey.ime.language.pack.data.LanguagePackDao
import com.nimbuskey.ime.language.pack.data.LanguagePackDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Provides the infrastructure singletons the Phase 3B Language Pack
 * Manager and its download worker depend on. Each of [LanguagePackDao],
 * [OkHttpClient], and [WorkManager] requires a builder call rather than a
 * bare constructor, so — following
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule]'s own
 * doc on why an explicit `@Module`/`@Provides` is needed for anything
 * Hilt cannot construct via `@Inject` alone — they are provided here
 * rather than annotated directly.
 */
@Module
@InstallIn(SingletonComponent::class)
object LanguagePackModule {

    @Provides
    @Singleton
    fun provideLanguagePackDatabase(@ApplicationContext context: Context): LanguagePackDatabase =
        Room.databaseBuilder(context, LanguagePackDatabase::class.java, LanguagePackDatabase.DATABASE_NAME)
            // Phase C/D: LanguagePackDatabase bumped to version 2 (tokenizerType)
            // and then 3 (isMultipart) for these additive columns — see that
            // class's own doc for why a destructive rebuild, not a Migration,
            // is correct here.
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun provideLanguagePackDao(database: LanguagePackDatabase): LanguagePackDao =
        database.languagePackDao()

    /**
     * A single shared [OkHttpClient] for every Phase 3B network call
     * (catalogue listing, signed-URL retrieval, and the actual model
     * download) — one connection pool rather than a new client per call
     * site (SRS §12.1 "TLS 1.3 only"; timeouts sized generously here
     * because a language-pack download is a bulk transfer, not a
     * latency-sensitive translation request like SRS §6.12's online
     * translation timeouts, which intentionally stay far tighter).
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    /**
     * [WorkManager] is deliberately *not* initialized here via
     * `WorkManager.initialize(...)` — per SRS §7.3's "Background jobs
     * (client): WorkManager", initialization is owned by
     * [com.nimbuskey.app.NimbusKeyApplication] implementing
     * `Configuration.Provider` with a [androidx.hilt.work.HiltWorkerFactory]
     * (so [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]'s
     * `@Inject` dependencies can be satisfied), which WorkManager's
     * on-demand initialization path picks up automatically the first time
     * [WorkManager.getInstance] is called — this provider is just that
     * call, exposed as an injectable singleton like every other
     * infrastructure dependency in this module.
     */
    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)

    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val READ_TIMEOUT_SECONDS = 60L
    private const val WRITE_TIMEOUT_SECONDS = 60L
}
