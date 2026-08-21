package com.nimbuskey.ime.translation.domain.di

import com.nimbuskey.ime.translation.domain.DefaultTranslationRepository
import com.nimbuskey.ime.translation.domain.TranslationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt binding for [TranslationRepository] (Phase 3A: Translation Domain
 * Layer), following the exact same pattern
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule] already
 * established for [com.nimbuskey.ime.translation.core.TranslationEngine]:
 * an interface dependency needs an explicit `@Binds` module, since Hilt
 * cannot otherwise infer which implementation to construct.
 *
 * Binds [DefaultTranslationRepository] — this phase's only implementation
 * — as a [Singleton], matching [DefaultTranslationRepository]'s own
 * `@Singleton` annotation and the process-lifetime assumption its doc
 * describes.
 *
 * [com.nimbuskey.ime.translation.domain.TranslationUseCase] needs no
 * module of its own: it is a concrete class with an `@Inject`
 * constructor, which Hilt can satisfy directly once this binding exists —
 * the same reasoning already documented on
 * [com.nimbuskey.ime.translation.core.TranslationCoordinator].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TranslationDomainModule {

    @Binds
    @Singleton
    abstract fun bindTranslationRepository(
        impl: DefaultTranslationRepository
    ): TranslationRepository
}
