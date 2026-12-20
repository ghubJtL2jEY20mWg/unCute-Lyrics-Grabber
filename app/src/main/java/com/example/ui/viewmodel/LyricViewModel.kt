package com.example.ui.viewmodel

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.LyricRepository
import com.example.data.SongResult
import com.example.data.genius.GeniusClient
import com.example.data.genius.GeniusLyricsOutcome
import com.example.data.genius.GeniusSearchOutcome
import com.example.data.genius.GeniusSearchResult
import com.example.data.genius.GeniusWebFetcher
import com.example.data.local.LyricDatabase
import com.example.data.local.LyricEntity
import com.example.service.MediaPlaybackTracker
import com.example.service.MediaTrackInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Results(val query: String, val items: List<GeniusSearchResult>) : SearchUiState
    data class NoResult(val query: String) : SearchUiState
    data class CloudflareBlocked(val verifyUrl: String, val message: String) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

sealed interface LyricsUiState {
    data object Empty : LyricsUiState
    data class Loading(val title: String, val artist: String, val geniusUrl: String) : LyricsUiState
    data class Loaded(val song: SongResult) : LyricsUiState
    data class CloudflareBlocked(
        val title: String,
        val artist: String,
        val verifyUrl: String,
        val message: String
    ) : LyricsUiState
    data class Error(
        val title: String,
        val artist: String,
        val geniusUrl: String,
        val message: String
    ) : LyricsUiState
}

class LyricViewModel(
    application: Application,
    private val repository: LyricRepository,
    private val observeMediaTracker: Boolean = true
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        repository = LyricRepository(
            lyricDao = LyricDatabase.getDatabase(application).lyricDao(),
            remoteDataSource = GeniusClient(GeniusWebFetcher(application.applicationContext))
        ),
        observeMediaTracker = true
    )

    val savedLyrics: StateFlow<List<LyricEntity>> = repository.savedLyrics
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _lyricsState = MutableStateFlow<LyricsUiState>(LyricsUiState.Empty)
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _isSavedCurrent = MutableStateFlow(false)
    val isSavedCurrent: StateFlow<Boolean> = _isSavedCurrent.asStateFlow()

    private val _hasNotificationAccess = MutableStateFlow(false)
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    private val _detectedTrack = MutableStateFlow<MediaTrackInfo?>(null)
    val detectedTrack: StateFlow<MediaTrackInfo?> = _detectedTrack.asStateFlow()

    private val _autoGrabEnabled = MutableStateFlow(true)
    val autoGrabEnabled: StateFlow<Boolean> = _autoGrabEnabled.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _pendingVerifyUrl = MutableStateFlow<String?>(null)
    val pendingVerifyUrl: StateFlow<String?> = _pendingVerifyUrl.asStateFlow()

    private val _includeTitleOnCopy = MutableStateFlow(false)
    val includeTitleOnCopy: StateFlow<Boolean> = _includeTitleOnCopy.asStateFlow()

    private val _lyricsFontSizeSp = MutableStateFlow(15)
    val lyricsFontSizeSp: StateFlow<Int> = _lyricsFontSizeSp.asStateFlow()

    private var lastAutoGrabbedKey: String? = null
    private var lastPendingRetryAction: (() -> Unit)? = null
    private var activeSearchJob: Job? = null
    private var activeLyricsJob: Job? = null

    init {
        refreshPermissionAndMedia(application)
        if (observeMediaTracker) {
            viewModelScope.launch {
                MediaPlaybackTracker.currentTrack.collect { track ->
                    onDetectedTrackUpdated(track)
                }
            }
        }
    }

    fun onDetectedTrackUpdated(track: MediaTrackInfo?) {
        _detectedTrack.value = track
        if (track == null || !_autoGrabEnabled.value) return
        if (track.title.isBlank()) return

        val key = track.dedupKey
        if (key == lastAutoGrabbedKey) {
            return
        }
        lastAutoGrabbedKey = key
        autoGrabTrack(track)
    }

    fun setAutoGrabEnabled(enabled: Boolean) {
        _autoGrabEnabled.value = enabled
        if (enabled) {
            val current = _detectedTrack.value
            if (current != null && current.title.isNotBlank() && current.dedupKey != lastAutoGrabbedKey) {
                lastAutoGrabbedKey = current.dedupKey
                autoGrabTrack(current)
            }
        }
    }

    fun refreshPermissionAndMedia(context: Context = getApplication()) {
        val enabled = MediaPlaybackTracker.isNotificationAccessEnabled(context)
        _hasNotificationAccess.value = enabled
        if (enabled) {
            MediaPlaybackTracker.refreshFromSystem(context)?.let { track ->
                onDetectedTrackUpdated(track)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun searchSongs(query: String = _searchQuery.value) {
        val trimmed = query.trim()
        activeLyricsJob?.cancel()
        _lyricsState.value = LyricsUiState.Empty
        if (trimmed.isEmpty()) {
            _searchState.value = SearchUiState.Error("Please enter an artist or song title.")
            return
        }
        _searchQuery.value = trimmed
        activeSearchJob?.cancel()
        activeSearchJob = viewModelScope.launch {
            _searchState.value = SearchUiState.Loading
            when (val outcome = repository.searchGenius(trimmed)) {
                is GeniusSearchOutcome.Success -> {
                    _searchState.value = if (outcome.results.isEmpty()) {
                        SearchUiState.NoResult(trimmed)
                    } else {
                        SearchUiState.Results(trimmed, outcome.results)
                    }
                }
                is GeniusSearchOutcome.CloudflareBlocked -> {
                    lastPendingRetryAction = { searchSongs(trimmed) }
                    _searchState.value = SearchUiState.CloudflareBlocked(
                        verifyUrl = outcome.verifyUrl,
                        message = outcome.message
                    )
                }
                is GeniusSearchOutcome.Error -> {
                    _searchState.value = SearchUiState.Error(outcome.message)
                }
            }
        }
    }

    fun selectSearchResult(result: GeniusSearchResult) {
        loadLyricsForTarget(
            title = result.title,
            artist = result.artist,
            url = result.url
        )
    }

    fun grabDetectedTrackNow() {
        val track = _detectedTrack.value ?: return
        if (track.title.isBlank()) {
            _lyricsState.value = LyricsUiState.Error(
                title = "Missing Track Metadata",
                artist = "",
                geniusUrl = "https://genius.com",
                message = "The active media notification did not include a song title."
            )
            return
        }
        lastAutoGrabbedKey = track.dedupKey
        autoGrabTrack(track)
    }

    private fun autoGrabTrack(track: MediaTrackInfo) {
        val query = track.toSearchQuery()
        _searchQuery.value = query
        activeSearchJob?.cancel()
        activeLyricsJob?.cancel()
        activeSearchJob = viewModelScope.launch {
            _searchState.value = SearchUiState.Loading
            _lyricsState.value = LyricsUiState.Loading(
                title = track.title,
                artist = track.artist.ifBlank { "Detecting artist..." },
                geniusUrl = repository.getGeniusSearchUrl(query)
            )

            when (val searchOutcome = repository.searchGenius(query)) {
                is GeniusSearchOutcome.Success -> {
                    val items = searchOutcome.results
                    if (items.isEmpty()) {
                        _searchState.value = SearchUiState.NoResult(query)
                        _lyricsState.value = LyricsUiState.Error(
                            title = track.title,
                            artist = track.artist,
                            geniusUrl = repository.getGeniusSearchUrl(query),
                            message = "No Result"
                        )
                    } else {
                        _searchState.value = SearchUiState.Results(query, items)
                        val bestMatch = pickBestMatch(items, track)
                        if (bestMatch != null) {
                            fetchLyricsInternal(bestMatch.title, bestMatch.artist, bestMatch.url)
                        } else {
                            _lyricsState.value = LyricsUiState.Error(
                                title = track.title,
                                artist = track.artist,
                                geniusUrl = repository.getGeniusSearchUrl(query),
                                message = "No Result"
                            )
                        }
                    }
                }
                is GeniusSearchOutcome.CloudflareBlocked -> {
                    lastPendingRetryAction = { autoGrabTrack(track) }
                    _searchState.value = SearchUiState.CloudflareBlocked(
                        verifyUrl = searchOutcome.verifyUrl,
                        message = searchOutcome.message
                    )
                    _lyricsState.value = LyricsUiState.CloudflareBlocked(
                        title = track.title,
                        artist = track.artist,
                        verifyUrl = searchOutcome.verifyUrl,
                        message = searchOutcome.message
                    )
                }
                is GeniusSearchOutcome.Error -> {
                    _searchState.value = SearchUiState.Error(searchOutcome.message)
                    _lyricsState.value = LyricsUiState.Error(
                        title = track.title,
                        artist = track.artist,
                        geniusUrl = repository.getGeniusSearchUrl(query),
                        message = searchOutcome.message
                    )
                }
            }
        }
    }

    private fun pickBestMatch(results: List<GeniusSearchResult>, track: MediaTrackInfo): GeniusSearchResult? {
        if (results.isEmpty()) return null
        val targetTitle = track.title.trim().lowercase()
        val targetArtist = track.artist.trim().lowercase()
        return results.firstOrNull { candidate ->
            candidate.title.lowercase().contains(targetTitle) &&
                (targetArtist.isBlank() || candidate.artist.lowercase().contains(targetArtist))
        } ?: results.first()
    }

    private fun loadLyricsForTarget(title: String, artist: String, url: String) {
        activeLyricsJob?.cancel()
        activeLyricsJob = viewModelScope.launch {
            fetchLyricsInternal(title, artist, url)
        }
    }

    private suspend fun fetchLyricsInternal(title: String, artist: String, url: String) {
        _lyricsState.value = LyricsUiState.Loading(title, artist, url)
        _isSavedCurrent.value = repository.isSaved(url)
        when (val outcome = repository.fetchLyricsByUrl(url)) {
            is GeniusLyricsOutcome.Success -> {
                val song = SongResult(
                    title = title,
                    artist = artist,
                    lyrics = outcome.lyrics,
                    geniusUrl = outcome.resolvedUrl
                )
                _lyricsState.value = LyricsUiState.Loaded(song)
                _isSavedCurrent.value = repository.isSaved(song.geniusUrl)
            }
            is GeniusLyricsOutcome.CloudflareBlocked -> {
                lastPendingRetryAction = { loadLyricsForTarget(title, artist, url) }
                _lyricsState.value = LyricsUiState.CloudflareBlocked(
                    title = title,
                    artist = artist,
                    verifyUrl = outcome.verifyUrl,
                    message = outcome.message
                )
            }
            is GeniusLyricsOutcome.Error -> {
                _lyricsState.value = LyricsUiState.Error(
                    title = title,
                    artist = artist,
                    geniusUrl = url,
                    message = outcome.message
                )
            }
        }
    }

    fun refreshCurrentScreen(context: Context = getApplication()) {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val enabled = MediaPlaybackTracker.isNotificationAccessEnabled(context)
                _hasNotificationAccess.value = enabled
                val freshTrack = if (enabled) MediaPlaybackTracker.refreshFromSystem(context) else null
                if (freshTrack != null) {
                    _detectedTrack.value = freshTrack
                }

                when (val current = _lyricsState.value) {
                    is LyricsUiState.Loaded -> {
                        fetchLyricsInternal(
                            title = current.song.title,
                            artist = current.song.artist,
                            url = current.song.geniusUrl
                        )
                    }
                    is LyricsUiState.Error -> {
                        if (current.geniusUrl.contains("/search?q=")) {
                            val track = _detectedTrack.value
                            if (track != null && _autoGrabEnabled.value) {
                                lastAutoGrabbedKey = null
                                onDetectedTrackUpdated(track)
                            } else if (_searchQuery.value.isNotBlank()) {
                                searchSongs(_searchQuery.value)
                            }
                        } else {
                            fetchLyricsInternal(current.title, current.artist, current.geniusUrl)
                        }
                    }
                    is LyricsUiState.CloudflareBlocked -> {
                        fetchLyricsInternal(current.title, current.artist, current.verifyUrl)
                    }
                    else -> {
                        val query = _searchQuery.value.trim()
                        val track = _detectedTrack.value
                        if (track != null && _autoGrabEnabled.value && track.title.isNotBlank()) {
                            lastAutoGrabbedKey = null
                            onDetectedTrackUpdated(track)
                        } else if (query.isNotBlank()) {
                            when (val outcome = repository.searchGenius(query)) {
                                is GeniusSearchOutcome.Success -> {
                                    _searchState.value = if (outcome.results.isEmpty()) {
                                        SearchUiState.NoResult(query)
                                    } else {
                                        SearchUiState.Results(query, outcome.results)
                                    }
                                }
                                is GeniusSearchOutcome.CloudflareBlocked -> {
                                    _searchState.value = SearchUiState.CloudflareBlocked(
                                        outcome.verifyUrl,
                                        outcome.message
                                    )
                                }
                                is GeniusSearchOutcome.Error -> {
                                    _searchState.value = SearchUiState.Error(outcome.message)
                                }
                            }
                        }
                    }
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun openVerificationSheet(url: String) {
        _pendingVerifyUrl.value = url
    }

    fun dismissVerificationSheet(retryPending: Boolean) {
        _pendingVerifyUrl.value = null
        if (retryPending) {
            lastPendingRetryAction?.invoke()
        }
    }

    fun loadSavedLyric(entity: LyricEntity) {
        viewModelScope.launch {
            val song = SongResult(
                title = entity.title,
                artist = entity.artist,
                lyrics = entity.lyrics,
                geniusUrl = entity.geniusUrl
            )
            _lyricsState.value = LyricsUiState.Loaded(song)
            _isSavedCurrent.value = true
        }
    }

    fun saveCurrentSong() {
        val loaded = _lyricsState.value as? LyricsUiState.Loaded ?: return
        viewModelScope.launch {
            repository.saveLyric(loaded.song)
            _isSavedCurrent.value = true
        }
    }

    fun deleteLyric(lyric: LyricEntity) {
        viewModelScope.launch {
            repository.deleteLyric(lyric)
            val currentLoaded = (_lyricsState.value as? LyricsUiState.Loaded)?.song
            if (currentLoaded?.geniusUrl == lyric.geniusUrl) {
                _isSavedCurrent.value = false
            }
        }
    }

    fun setIncludeTitleOnCopy(include: Boolean) {
        _includeTitleOnCopy.value = include
    }

    fun increaseLyricsFontSize() {
        _lyricsFontSizeSp.value = (_lyricsFontSizeSp.value + 1).coerceAtMost(24)
    }

    fun decreaseLyricsFontSize() {
        _lyricsFontSizeSp.value = (_lyricsFontSizeSp.value - 1).coerceAtLeast(11)
    }

    fun copyLyrics(context: Context = getApplication()): String? {
        val loaded = _lyricsState.value as? LyricsUiState.Loaded ?: return null
        val song = loaded.song
        val textToCopy = if (_includeTitleOnCopy.value) {
            "${song.title} - ${song.artist}\n\n${song.lyrics}"
        } else {
            song.lyrics
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Lyrics", textToCopy))
        return textToCopy
    }

    fun clearLyricsSelection() {
        _lyricsState.value = LyricsUiState.Empty
    }

    fun clearSearchResults() {
        activeSearchJob?.cancel()
        _searchState.value = SearchUiState.Idle
    }

    class Factory(
        private val application: Application,
        private val repository: LyricRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LyricViewModel(application, repository) as T
        }
    }
}
