package com.nimbuskey.ime.translation.core.di

import com.nimbuskey.ime.translation.core.LanguageDetector
import com.nimbuskey.ime.translation.core.UnavailableLanguageDetector
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt binding for [LanguageDetector] (Phase 4.3.1: Language Detection –
 * Assessment & Foundation), following the exact pattern
 * [com.nimbuskey.ime.translation.core.di.TranslationEngineModule] already
 * established for [com.nimbuskey.ime.translation.core.TranslationEngine]:
 * an interface dependency needs an explicit `@Binds` module, since Hilt
 * cannot otherwise infer which implementation to construct.
 *
 * Kept as its own module — deliberately not folded into
 * [TranslationEngineModule] — because that module's own doc scopes it to
 * "every `translation.offline` <-> `translation.core` wiring decision"
 * for translation specifically (including the unrelated
 * `OnnxSessionCache` eviction-listener binding it also owns); language
 * detection is a distinct capability with its own single-implementation
 * binding, not a variant of translation engine selection.
 *
 * Binds [UnavailableLanguageDetector] — this phase's only implementation
 * — as a [Singleton], matching that class's own `@Singleton` annotation.
 * A later phase introducing a real detector is expected to either swap
 * this single `@Binds` target (single-detector case) or introduce a
 * `Set<LanguageDetector>` multibinding plus a composite selector
 * (multi-detector case), exactly mirroring
 * [com.nimbuskey.ime.translation.core.CompositeTranslationEngine]'s
 * precedent if/when more than one detector implementation exists.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class LanguageDetectionModule {

    @Binds
    @Singleton
    abstract fun bindLanguageDetector(
        impl: UnavailableLanguageDetector
    ): LanguageDetector
}
