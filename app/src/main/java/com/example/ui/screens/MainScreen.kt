package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.genius.GeniusSearchResult
import com.example.data.local.LyricEntity
import com.example.service.MediaTrackInfo
import com.example.ui.viewmodel.LyricViewModel
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.SearchUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: LyricViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val savedLyrics by viewModel.savedLyrics.collectAsStateWithLifecycle()
    val isSavedCurrent by viewModel.isSavedCurrent.collectAsStateWithLifecycle()
    val hasNotificationAccess by viewModel.hasNotificationAccess.collectAsStateWithLifecycle()
    val detectedTrack by viewModel.detectedTrack.collectAsStateWithLifecycle()
    val autoGrabEnabled by viewModel.autoGrabEnabled.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val pendingVerifyUrl by viewModel.pendingVerifyUrl.collectAsStateWithLifecycle()
    val includeTitleOnCopy by viewModel.includeTitleOnCopy.collectAsStateWithLifecycle()
    val lyricsFontSizeSp by viewModel.lyricsFontSizeSp.collectAsStateWithLifecycle()

    val context = LocalContext.current

    val canNavigateBack = selectedTab != 0 ||
        lyricsState !is LyricsUiState.Empty ||
        searchState !is SearchUiState.Idle

    BackHandler(enabled = canNavigateBack) {
        when {
            selectedTab != 0 -> selectedTab = 0
            lyricsState !is LyricsUiState.Empty -> {
                viewModel.clearLyricsSelection()
                if (searchState !is SearchUiState.Results) {
                    viewModel.clearSearchResults()
                }
            }
            searchState !is SearchUiState.Idle -> {
                viewModel.clearSearchResults()
            }
        }
    }

    // Refresh permission state & active media session whenever user opens or returns to the app
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionAndMedia(context)
    }

    pendingVerifyUrl?.let { verifyUrl ->
        CloudflareVerifyDialog(
            url = verifyUrl,
            onDismiss = { viewModel.dismissVerificationSheet(retryPending = false) },
            onVerifiedRetry = { viewModel.dismissVerificationSheet(retryPending = true) }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            CompactTopBar()
        },
        bottomBar = {
            CompactBottomBar(
                selectedTab = selectedTab,
                savedCount = savedLyrics.size,
                onSelectTab = { selectedTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> GrabberTab(
                    searchQuery = searchQuery,
                    searchState = searchState,
                    lyricsState = lyricsState,
                    isSavedCurrent = isSavedCurrent,
                    hasNotificationAccess = hasNotificationAccess,
                    detectedTrack = detectedTrack,
                    autoGrabEnabled = autoGrabEnabled,
                    isRefreshing = isRefreshing,
                    includeTitleOnCopy = includeTitleOnCopy,
                    lyricsFontSizeSp = lyricsFontSizeSp,
                    onQueryChange = viewModel::updateSearchQuery,
                    onSearch = { viewModel.searchSongs() },
                    onSelectResult = { viewModel.selectSearchResult(it) },
                    onBackToResults = { viewModel.clearLyricsSelection() },
                    onRefresh = { viewModel.refreshCurrentScreen(context) },
                    onToggleAutoGrab = viewModel::setAutoGrabEnabled,
                    onGrabDetectedNow = { viewModel.grabDetectedTrackNow() },
                    onToggleIncludeTitle = viewModel::setIncludeTitleOnCopy,
                    onIncreaseFontSize = viewModel::increaseLyricsFontSize,
                    onDecreaseFontSize = viewModel::decreaseLyricsFontSize,
                    onCopyLyrics = {
                        val copied = viewModel.copyLyrics(context)
                        if (copied != null) {
                            val msg = if (includeTitleOnCopy) {
                                "Lyrics copied (with title)"
                            } else {
                                "Lyrics copied (without title)"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSaveSong = {
                        viewModel.saveCurrentSong()
                        Toast.makeText(context, "Saved to Library", Toast.LENGTH_SHORT).show()
                    },
                    onOpenUrl = { url -> openExternalUrl(context, url) },
                    onOpenVerify = { url -> viewModel.openVerificationSheet(url) },
                    onOpenListenerSettings = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        } catch (_: Exception) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            } catch (_: Exception) {
                                Toast.makeText(
                                    context,
                                    "Open System Settings > Notification access to enable",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                )
                1 -> LibraryTab(
                    savedLyrics = savedLyrics,
                    onDelete = {
                        viewModel.deleteLyric(it)
                        Toast.makeText(context, "Removed from Library", Toast.LENGTH_SHORT).show()
                    },
                    onSelect = { lyric ->
                        viewModel.loadSavedLyric(lyric)
                        selectedTab = 0
                    }
                )
                2 -> AboutTab(onOpenUrl = { openExternalUrl(context, it) })
            }
        }
    }
}

@Composable
private fun CompactTopBar() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("compact_top_bar")
    ) {
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "unCute Lyrics Grabber",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactBottomBar(
    selectedTab: Int,
    savedCount: Int,
    onSelectTab: (Int) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("compact_bottom_bar")
    ) {
        Row(
            modifier = Modifier
                .navigationBarsPadding()
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactBottomBarItem(
                icon = Icons.Default.Search,
                label = "Grabber",
                selected = selectedTab == 0,
                onClick = { onSelectTab(0) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_grabber")
            )
            CompactBottomBarItem(
                icon = Icons.Default.Bookmark,
                label = "Library ($savedCount)",
                selected = selectedTab == 1,
                onClick = { onSelectTab(1) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_library")
            )
            CompactBottomBarItem(
                icon = Icons.Default.Info,
                label = "About",
                selected = selectedTab == 2,
                onClick = { onSelectTab(2) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_about")
            )
        }
    }
}

@Composable
private fun CompactBottomBarItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .fillMaxHeight()
            .padding(vertical = 4.dp, horizontal = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabberTab(
    searchQuery: String,
    searchState: SearchUiState,
    lyricsState: LyricsUiState,
    isSavedCurrent: Boolean,
    hasNotificationAccess: Boolean,
    detectedTrack: MediaTrackInfo?,
    autoGrabEnabled: Boolean,
    isRefreshing: Boolean,
    includeTitleOnCopy: Boolean,
    lyricsFontSizeSp: Int,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectResult: (GeniusSearchResult) -> Unit,
    onBackToResults: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAutoGrab: (Boolean) -> Unit,
    onGrabDetectedNow: () -> Unit,
    onToggleIncludeTitle: (Boolean) -> Unit,
    onIncreaseFontSize: () -> Unit,
    onDecreaseFontSize: () -> Unit,
    onCopyLyrics: () -> Unit,
    onSaveSong: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenVerify: (String) -> Unit,
    onOpenListenerSettings: () -> Unit
) {
    val focusManager = LocalFocusManager.current

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier
            .fillMaxSize()
            .testTag("pull_to_refresh_box")
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Priority 2 & 3: Active Media Notification Status & Detected Metadata Card
            item {
                MediaDetectionCard(
                    hasNotificationAccess = hasNotificationAccess,
                    detectedTrack = detectedTrack,
                    autoGrabEnabled = autoGrabEnabled,
                    onOpenSettings = onOpenListenerSettings,
                    onToggleAutoGrab = onToggleAutoGrab,
                    onGrabNow = onGrabDetectedNow
                )
            }

            // Priority 1: Aligned & Compact Manual Search Bar + "All Search Results" under Search button
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .testTag("search_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Artist & song title",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = onQueryChange,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("search_input"),
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(
                                            onSearch = {
                                                focusManager.clearFocus()
                                                onSearch()
                                            }
                                        )
                                    )
                                }

                                if (searchQuery.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(28.dp)
                                            .clickable { onQueryChange("") }
                                            .testTag("clear_search_button"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "Clear search",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                onSearch()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .fillMaxHeight()
                                .testTag("search_button"),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search Genius",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Search", fontSize = 13.sp)
                        }
                    }

                    if (lyricsState !is LyricsUiState.Empty && searchState is SearchUiState.Results) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(onClick = onBackToResults)
                                    .testTag("back_to_results_button"),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "All Search Results",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Lyrics Viewer (when a song is loading, loaded, or errored)
            if (lyricsState !is LyricsUiState.Empty) {
                item {
                    LyricsPanel(
                        lyricsState = lyricsState,
                        isSavedCurrent = isSavedCurrent,
                        includeTitleOnCopy = includeTitleOnCopy,
                        lyricsFontSizeSp = lyricsFontSizeSp,
                        onToggleIncludeTitle = onToggleIncludeTitle,
                        onIncreaseFontSize = onIncreaseFontSize,
                        onDecreaseFontSize = onDecreaseFontSize,
                        onCopyLyrics = onCopyLyrics,
                        onSaveSong = onSaveSong,
                        onOpenUrl = onOpenUrl,
                        onOpenVerify = onOpenVerify,
                        onRetry = onRefresh
                    )
                }
            }

            // Search Results List (shown when Empty lyrics OR user wants to pick another match)
            when (searchState) {
                is SearchUiState.Loading -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_loading_card"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text("Searching Genius.com...", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }

                is SearchUiState.Results -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            Text(
                                text = "Genius Search Results (${searchState.items.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        items(searchState.items, key = { it.url }) { result ->
                            SearchResultCard(
                                result = result,
                                onClick = { onSelectResult(result) }
                            )
                        }
                    }
                }

                is SearchUiState.NoResult -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("no_result_card"),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SearchOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "No Result",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "No matching Genius songs found for \"${searchState.query}\".",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                is SearchUiState.CloudflareBlocked -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            ErrorOrVerifyCard(
                                title = "Genius Verification Required",
                                message = searchState.message,
                                primaryLabel = "Verify Genius",
                                onPrimaryClick = { onOpenVerify(searchState.verifyUrl) },
                                secondaryLabel = "Open in Browser",
                                onSecondaryClick = { onOpenUrl(searchState.verifyUrl) }
                            )
                        }
                    }
                }

                is SearchUiState.Error -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            ErrorOrVerifyCard(
                                title = "Search Failed",
                                message = searchState.message,
                                primaryLabel = "Retry",
                                onPrimaryClick = onSearch,
                                secondaryLabel = if (searchQuery.isNotBlank()) "Open Genius Search" else null,
                                onSecondaryClick = {
                                    val encoded = Uri.encode(searchQuery.trim())
                                    onOpenUrl("https://genius.com/search?q=$encoded")
                                }
                            )
                        }
                    }
                }

                SearchUiState.Idle -> {
                    if (lyricsState is LyricsUiState.Empty) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lyrics,
                                        contentDescription = null,
                                        modifier = Modifier.size(30.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Search Genius or Play Music",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Enter an artist and song title above to view real Genius results, or enable Notification Access to auto-detect playing tracks. Swipe down anytime to refresh.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryTab(
    savedLyrics: List<LyricEntity>,
    onDelete: (LyricEntity) -> Unit,
    onSelect: (LyricEntity) -> Unit
) {
    if (savedLyrics.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LibraryMusic,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.outline
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "No saved lyrics yet.",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Save any grabbed song to keep it offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "Saved Lyrics (${savedLyrics.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            items(savedLyrics, key = { it.id }) { item ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(item) },
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { onDelete(item) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete saved lyrics",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AboutTab(onOpenUrl: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "unCute Lyrics Grabber",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Detects active media notifications, grabs real Genius.com search results and structured lyrics pages, and lets you copy lyrics with or without titles.",
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Genius.com",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "All lyrics and song pages link directly to Genius.com.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onOpenUrl("https://genius.com") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Visit Genius.com", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun openExternalUrl(context: android.content.Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open browser for $url", Toast.LENGTH_SHORT).show()
    }
}
