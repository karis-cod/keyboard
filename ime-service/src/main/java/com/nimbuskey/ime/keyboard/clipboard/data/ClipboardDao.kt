package com.nimbuskey.ime.keyboard.clipboard.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ClipboardDao {
    @Query("SELECT * FROM clipboard_history ORDER BY isPinned DESC, timestamp DESC")
    fun observeAll(): Flow<List<ClipboardEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ClipboardEntity)

    @Update
    suspend fun update(entity: ClipboardEntity)

    @Delete
    suspend fun delete(entity: ClipboardEntity)

    @Query("DELETE FROM clipboard_history WHERE isPinned = 0")
    suspend fun clearHistory()

    @Query("SELECT * FROM clipboard_history WHERE text = :text LIMIT 1")
    suspend fun getByText(text: String): ClipboardEntity?
}
