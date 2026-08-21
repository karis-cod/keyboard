package com.nimbuskey.ime.language.pack.data

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Local database holding the language pack registry mirror (SRS §11.8
 * server registry; this is the on-device copy plus download-state
 * bookkeeping [LanguagePackEntity] describes).
 *
 * Deliberately its own [RoomDatabase] rather than a shared app-wide one:
 * this is this codebase's first Room usage, and per the AI Development
 * Guide's "avoid unnecessary abstractions... not speculatively elsewhere,"
 * a single-purpose database for a single-purpose entity is the minimal
 * correct shape today. A later phase that adds more Room-backed entities
 * (e.g. persisted Translation History, PRD §6.2.1) can evaluate
 * consolidating into one database at that point, without this class's
 * consumers ([com.nimbuskey.ime.language.pack.LanguagePackManager])
 * needing to change.
 *
 * Version bumped 1 -> 2 for Phase C's additive
 * [LanguagePackEntity.tokenizerType] column, and 2 -> 3 for Phase D's
 * additive [LanguagePackEntity.isMultipart] column. No `Migration` object is
 * provided — [com.nimbuskey.ime.language.pack.di.LanguagePackModule]
 * builds this database with `.fallbackToDestructiveMigration()`, which is
 * the correct call at this project's current stage (no shipped release,
 * no real user data yet — every row this table has ever held is a
 * server-catalogue mirror, trivially rebuilt on next
 * [com.nimbuskey.ime.language.pack.LanguagePackManager.refreshCatalogue]
 * call, and any in-progress download simply restarts). A real `Migration`
 * becomes necessary starting with Phase 5+ once this table can hold state
 * a destructive rebuild would be user-visibly destructive to lose.
 */
@Database(
    entities = [LanguagePackEntity::class],
    version = 3,
    exportSchema = true
)
abstract class LanguagePackDatabase : RoomDatabase() {
    abstract fun languagePackDao(): LanguagePackDao

    companion object {
        const val DATABASE_NAME = "nimbuskey_language_packs.db"
    }
}
