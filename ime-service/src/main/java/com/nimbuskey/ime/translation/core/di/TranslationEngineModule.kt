package com.nimbuskey.ime.translation.core.di

import com.nimbuskey.ime.language.pack.LanguagePackEvictionListener
import com.nimbuskey.ime.translation.core.CompositeTranslationEngine
import com.nimbuskey.ime.translation.core.TranslationEngine
import com.nimbuskey.ime.translation.core.UnavailableTranslationEngine
import com.nimbuskey.ime.translation.offline.OfflineTranslationProvider
import com.nimbuskey.ime.translation.offline.OnnxSessionCache
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * Hilt binding for [TranslationEngine] (SRS §8.1 `TranslationProvider`
 * DI-graph swap-ability: "adding a provider is a DI-graph change, not a
 * `translation-core` code change").
 *
 * Phase 2C-2A bound [UnavailableTranslationEngine] directly as the sole
 * [TranslationEngine], with a doc note that "a later phase swaps this
 * single line to bind a real offline/online engine instead." Phase 3D is
 * that phase: [TranslationCoordinator][com.nimbuskey.ime.translation.core.TranslationCoordinator]'s
 * single-[TranslationEngine] constructor dependency now resolves to
 * [CompositeTranslationEngine], which itself selects among every engine
 * multibound into the `Set<TranslationEngine>` below (currently
 * [OfflineTranslationProvider] real implementation and 
 * [UnavailableTranslationEngine] as the guaranteed fallback).
 *
 * Also binds [OnnxSessionCache] into the `Set<LanguagePackEvictionListener>`
 * [com.nimbuskey.ime.language.pack.LanguagePackManager] injects, so a
 * deleted pack's in-memory ONNX session is released immediately (see
 * [LanguagePackEvictionListener]'s doc for why that binding lives here
 * rather than in `LanguagePackModule`: it is a `translation.offline`
 * implementation of a `language.pack` interface, and this module already
 * owns every `translation.offline` <-> `translation.core` wiring
 * decision).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TranslationEngineModule {

    @Binds
    @Singleton
    abstract fun bindTranslationEngine(
        impl: CompositeTranslationEngine
    ): TranslationEngine

    @Binds
    @IntoSet
    abstract fun bindUnavailableTranslationEngine(
        impl: UnavailableTranslationEngine
    ): TranslationEngine

    @Binds
    @IntoSet
    abstract fun bindOfflineTranslationProvider(
        impl: OfflineTranslationProvider
    ): TranslationEngine

    @Binds
    @IntoSet
    abstract fun bindOnnxSessionCacheAsEvictionListener(
        impl: OnnxSessionCache
    ): LanguagePackEvictionListener
}
