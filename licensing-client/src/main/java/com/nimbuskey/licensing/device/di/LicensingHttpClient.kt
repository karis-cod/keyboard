package com.nimbuskey.licensing.device.di

import javax.inject.Qualifier

/**
 * Distinguishes this module's [okhttp3.OkHttpClient] from the other
 * `OkHttpClient` bindings Hilt merges into the same `SingletonComponent`
 * from other Gradle modules — `:ime-service`'s
 * [com.nimbuskey.ime.language.pack.di.LanguagePackModule] provides an
 * *unqualified* `@Singleton OkHttpClient` of its own for bulk language-pack
 * downloads, and `:ime-service`'s `OnlineTranslationModule` provides a
 * [com.nimbuskey.ime.translation.online.di.TranslationHttpClient]-qualified
 * one for translation calls. Without a qualifier here, this module's
 * unqualified `provideOkHttpClient()` collides with `LanguagePackModule`'s
 * unqualified one — `[Dagger/DuplicateBindings] okhttp3.OkHttpClient is
 * bound multiple times` — even though `:licensing-client` has no Gradle
 * dependency on `:ime-service` (SRS §3.2 module boundaries), because Hilt's
 * merged `SingletonComponent` is assembled from every module `:app`
 * depends on, not just directly-coupled ones. Same pattern as
 * `TranslationHttpClient`, just for this module's own client.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LicensingHttpClient
