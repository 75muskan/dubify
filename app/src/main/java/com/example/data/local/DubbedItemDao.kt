package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DubbedItemDao {
    @Query("SELECT * FROM dubbed_items ORDER BY createdAtMs DESC")
    fun getAllItems(): Flow<List<DubbedItemEntity>>

    @Query("SELECT * FROM dubbed_items WHERE id = :id LIMIT 1")
    fun observeItemById(id: String): Flow<DubbedItemEntity?>

    @Query("SELECT * FROM dubbed_items WHERE id = :id LIMIT 1")
    suspend fun getItemById(id: String): DubbedItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: DubbedItemEntity)

    @Query("UPDATE dubbed_items SET lastPositionMs = :positionMs WHERE id = :id")
    suspend fun updateLastPosition(id: String, positionMs: Long)

    @Query("UPDATE dubbed_items SET bookmarksJson = :bookmarksJson WHERE id = :id")
    suspend fun updateBookmarks(id: String, bookmarksJson: String)

    @Query("DELETE FROM dubbed_items WHERE id = :id")
    suspend fun deleteById(id: String)
}
