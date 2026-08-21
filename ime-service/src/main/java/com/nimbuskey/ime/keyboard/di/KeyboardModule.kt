package com.nimbuskey.ime.keyboard.di

import com.nimbuskey.ime.keyboard.LocalSuggestionProvider
import com.nimbuskey.ime.keyboard.SuggestionProvider
import com.nimbuskey.ime.keyboard.dictionary.AssetDictionaryProvider
import com.nimbuskey.ime.keyboard.dictionary.DictionaryProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class KeyboardModule {

    @Binds
    @Singleton
    abstract fun bindSuggestionProvider(
        impl: LocalSuggestionProvider
    ): SuggestionProvider

    /**
     * Phase 3 Part 1 — Suggestion Engine Reconstruction: the base
     * vocabulary source is now a swappable [DictionaryProvider] rather
     * than being read directly by [LocalSuggestionProvider]. Bound here
     * to [AssetDictionaryProvider] (the current on-device asset file);
     * swapping to a different source later (a bundled Room-backed
     * dictionary, a downloaded language pack, etc.) only requires
     * changing this binding.
     */
    @Binds
    @Singleton
    abstract fun bindDictionaryProvider(
        impl: AssetDictionaryProvider
    ): DictionaryProvider
}
