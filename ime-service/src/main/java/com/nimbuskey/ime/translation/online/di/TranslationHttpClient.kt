package com.nimbuskey.ime.translation.online.di

import javax.inject.Qualifier

/**
 * Distinguishes the short-timeout [okhttp3.OkHttpClient] [TranslateApi][com.nimbuskey.ime.translation.online.TranslateApi]
 * uses from the bulk-transfer-timeout client
 * [com.nimbuskey.ime.language.pack.di.LanguagePackModule] provides for
 * language-pack downloads — the two must never be accidentally swapped,
 * since sharing the pack-download client's generous timeouts would blow
 * through SRS §6.12's online-translation latency budget on every slow
 * network condition instead of failing over to offline translation
 * promptly.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationHttpClient
