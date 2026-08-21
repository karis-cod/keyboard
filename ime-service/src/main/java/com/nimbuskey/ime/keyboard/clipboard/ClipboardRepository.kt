package com.nimbuskey.ime.keyboard.clipboard

import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardDao
import com.nimbuskey.ime.keyboard.clipboard.data.ClipboardEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ClipboardRepository @Inject constructor(
    private val clipboardDao: ClipboardDao
) {
    val history: Flow<List<ClipboardEntity>> = clipboardDao.observeAll()

    suspend fun saveClip(text: String) {
        if (text.isBlank()) return
        val existing = clipboardDao.getByText(text)
        if (existing != null) {
            clipboardDao.update(existing.copy(timestamp = System.currentTimeMillis()))
        } else {
            clipboardDao.insert(ClipboardEntity(text = text, timestamp = System.currentTimeMillis()))
        }
    }

    suspend fun togglePin(entity: ClipboardEntity) {
        clipboardDao.update(entity.copy(isPinned = !entity.isPinned))
    }

    suspend fun deleteClip(entity: ClipboardEntity) {
        clipboardDao.delete(entity)
    }

    suspend fun clearHistory() {
        clipboardDao.clearHistory()
    }
}
