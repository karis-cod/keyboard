package com.nimbuskey.ime.keyboard.clipboard.di

import android.content.Context
import androidx.room.Room
import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardDao
import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ClipboardModule {
    @Provides
    @Singleton
    fun provideClipboardDatabase(@ApplicationContext context: Context): ClipboardDatabase {
        return Room.databaseBuilder(
            context,
            ClipboardDatabase::class.java,
            "clipboard_database"
        ).build()
    }

    @Provides
    fun provideClipboardDao(database: ClipboardDatabase): ClipboardDao {
        return database.clipboardDao()
    }
}
