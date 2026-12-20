package com.example.data

import com.example.data.genius.GeniusLyricsOutcome
import com.example.data.genius.GeniusRemoteDataSource
import com.example.data.genius.GeniusSearchOutcome
import com.example.data.genius.GeniusSearchResult
import com.example.data.local.LyricDao
import com.example.data.local.LyricEntity
import kotlinx.coroutines.flow.Flow
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class SongResult(
    val title: String,
    val artist: String,
    val lyrics: String,
    val geniusUrl: String
)

class LyricRepository(
    private val lyricDao: LyricDao,
    private val remoteDataSource: GeniusRemoteDataSource
) {
    val savedLyrics: Flow<List<LyricEntity>> = lyricDao.getAllLyrics()

    fun searchSaved(query: String): Flow<List<LyricEntity>> = lyricDao.searchSavedLyrics(query)

    suspend fun saveLyric(song: SongResult): Long {
        val existing = lyricDao.findByUrl(song.geniusUrl)
        val entity = LyricEntity(
            id = existing?.id ?: 0L,
            title = song.title,
            artist = song.artist,
            lyrics = song.lyrics,
            geniusUrl = song.geniusUrl,
            createdAt = System.currentTimeMillis()
        )
        return lyricDao.insertLyric(entity)
    }

    suspend fun isSaved(geniusUrl: String): Boolean {
        return lyricDao.findByUrl(geniusUrl) != null
    }

    suspend fun deleteLyric(lyric: LyricEntity) = lyricDao.deleteLyric(lyric)

    fun getGeniusSearchUrl(query: String): String {
        val encoded = try {
            URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.toString())
        } catch (_: Exception) {
            query.trim()
        }
        return "https://genius.com/search?q=$encoded"
    }

    suspend fun searchGenius(query: String): GeniusSearchOutcome {
        return remoteDataSource.searchSongs(query)
    }

    suspend fun fetchLyricsForResult(result: GeniusSearchResult): GeniusLyricsOutcome {
        return remoteDataSource.fetchLyrics(result.url)
    }

    suspend fun fetchLyricsByUrl(url: String): GeniusLyricsOutcome {
        return remoteDataSource.fetchLyrics(url)
    }
}
