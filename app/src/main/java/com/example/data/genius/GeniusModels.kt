package com.example.data.genius

data class GeniusSearchResult(
    val id: Long,
    val title: String,
    val artist: String,
    val url: String,
    val thumbnailUrl: String? = null
)

sealed interface GeniusSearchOutcome {
    data class Success(val results: List<GeniusSearchResult>) : GeniusSearchOutcome
    data class CloudflareBlocked(val verifyUrl: String, val message: String) : GeniusSearchOutcome
    data class Error(val message: String) : GeniusSearchOutcome
}

sealed interface GeniusLyricsOutcome {
    data class Success(val lyrics: String, val resolvedUrl: String) : GeniusLyricsOutcome
    data class CloudflareBlocked(val verifyUrl: String, val message: String) : GeniusLyricsOutcome
    data class Error(val message: String) : GeniusLyricsOutcome
}
