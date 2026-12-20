package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LyricDao {
    @Query("SELECT * FROM lyrics ORDER BY createdAt DESC")
    fun getAllLyrics(): Flow<List<LyricEntity>>

    @Query("SELECT * FROM lyrics WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' ORDER BY createdAt DESC")
    fun searchSavedLyrics(query: String): Flow<List<LyricEntity>>

    @Query("SELECT * FROM lyrics WHERE geniusUrl = :url LIMIT 1")
    suspend fun findByUrl(url: String): LyricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLyric(lyric: LyricEntity): Long

    @Delete
    suspend fun deleteLyric(lyric: LyricEntity)
}
