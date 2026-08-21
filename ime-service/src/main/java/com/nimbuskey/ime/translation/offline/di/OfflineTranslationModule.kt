package com.nimbuskey.ime.translation.offline.di

import com.nimbuskey.ime.translation.offline.DefaultLanguageRegistry
import com.nimbuskey.ime.translation.offline.DefaultModelLoader
import com.nimbuskey.ime.translation.offline.OnnxOfflineTranslationProvider
import com.nimbuskey.ime.translation.offline.LanguageRegistry
import com.nimbuskey.ime.translation.offline.ModelLoader
import com.nimbuskey.ime.translation.offline.OfflineTranslationProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module for providing offline translation infrastructure (Phase 3D).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OfflineTranslationModule {

    @Binds
    @Singleton
    abstract fun bindLanguageRegistry(
        impl: DefaultLanguageRegistry
    ): LanguageRegistry

    @Binds
    @Singleton
    abstract fun bindModelLoader(
        impl: DefaultModelLoader
    ): ModelLoader

    @Binds
    @Singleton
    abstract fun bindOfflineTranslationProvider(
        impl: OnnxOfflineTranslationProvider
    ): OfflineTranslationProvider
}
