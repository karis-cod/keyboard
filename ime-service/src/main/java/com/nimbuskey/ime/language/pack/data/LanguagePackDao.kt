package com.nimbuskey.ime.language.pack.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LanguagePackDao {

    /** Backs [com.nimbuskey.ime.language.pack.LanguagePackManager.packs] —
     * every row, reactively, so a download-progress update written by
     * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker]
     * is reflected in the Settings UI without a manual refresh. */
    @Query("SELECT * FROM language_packs ORDER BY sourceLanguageCode, targetLanguageCode")
    fun observeAll(): Flow<List<LanguagePackEntity>>

    @Query("SELECT * FROM language_packs")
    suspend fun getAll(): List<LanguagePackEntity>

    @Query("SELECT * FROM language_packs WHERE id = :id")
    suspend fun getById(id: String): LanguagePackEntity?

    @Query("SELECT * FROM language_packs WHERE sourceLanguageCode = :sourceLanguageCode AND targetLanguageCode = :targetLanguageCode LIMIT 1")
    suspend fun getByPair(sourceLanguageCode: String, targetLanguageCode: String): LanguagePackEntity?

    /** Insert-or-replace by primary key (SRS §7.4 catalogue sync: a
     * re-fetched pack with the same id overwrites the stale row; a
     * pause/resume/progress update is also just a replace of the same
     * row). */
    @Upsert
    suspend fun upsert(entity: LanguagePackEntity)

    @Delete
    suspend fun delete(entity: LanguagePackEntity)

    @Query("DELETE FROM language_packs WHERE id = :id")
    suspend fun deleteById(id: String)
}
