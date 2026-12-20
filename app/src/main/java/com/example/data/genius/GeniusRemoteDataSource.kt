package com.example.data.genius

interface GeniusRemoteDataSource {
    suspend fun searchSongs(query: String): GeniusSearchOutcome
    suspend fun fetchLyrics(songUrl: String): GeniusLyricsOutcome
}
