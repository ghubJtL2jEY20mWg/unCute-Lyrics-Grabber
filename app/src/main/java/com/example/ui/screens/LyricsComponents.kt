package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.genius.GeniusSearchResult
import com.example.service.MediaTrackInfo
import com.example.ui.theme.lyricsBodyTextStyle
import com.example.ui.viewmodel.LyricsUiState

sealed interface LyricBlock {
    data class SectionTag(val tag: String) : LyricBlock
    data class Stanza(val text: String) : LyricBlock
}

fun parseLyricBlocks(lyrics: String): List<LyricBlock> {
    val blocks = mutableListOf<LyricBlock>()
    val stanzaLines = mutableListOf<String>()

    fun flushStanza() {
        if (stanzaLines.isNotEmpty()) {
            blocks.add(LyricBlock.Stanza(stanzaLines.joinToString("\n")))
            stanzaLines.clear()
        }
    }

    for (rawLine in lyrics.lines()) {
        val trimmed = rawLine.trim()
        when {
            trimmed.startsWith("[") && trimmed.endsWith("]") -> {
                flushStanza()
                blocks.add(LyricBlock.SectionTag(trimmed))
            }
            trimmed.isEmpty() -> {
                flushStanza()
            }
            else -> {
                stanzaLines.add(rawLine.trimEnd())
            }
        }
    }
    flushStanza()
    return blocks
}

@Composable
fun MediaDetectionCard(
    hasNotificationAccess: Boolean,
    detectedTrack: MediaTrackInfo?,
    autoGrabEnabled: Boolean,
    onOpenSettings: () -> Unit,
    onToggleAutoGrab: (Boolean) -> Unit,
    onGrabNow: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detected_media_card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (hasNotificationAccess) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                        contentDescription = null,
                        tint = if (hasNotificationAccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hasNotificationAccess) "Media Listener Active" else "Notification Access Needed",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!hasNotificationAccess) {
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(32.dp)
                            .testTag("enable_listener_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Enable", fontSize = 12.sp)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Auto-Grab",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = autoGrabEnabled,
                            onCheckedChange = onToggleAutoGrab,
                            modifier = Modifier
                                .testTag("auto_grab_switch")
                        )
                    }
                }
            }

            if (detectedTrack != null) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = detectedTrack.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = detectedTrack.artist.ifBlank { "Artist not provided" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onGrabNow,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(32.dp)
                            .testTag("grab_detected_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Grab", fontSize = 12.sp)
                    }
                }
            } else if (hasNotificationAccess) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Listening for music notifications (play a track or pull down to check).",
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SearchResultCard(
    result: GeniusSearchResult,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("search_result_item"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = result.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Load lyrics page",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun LyricsPanel(
    lyricsState: LyricsUiState,
    isSavedCurrent: Boolean,
    includeTitleOnCopy: Boolean,
    lyricsFontSizeSp: Int,
    onToggleIncludeTitle: (Boolean) -> Unit,
    onIncreaseFontSize: () -> Unit,
    onDecreaseFontSize: () -> Unit,
    onCopyLyrics: () -> Unit,
    onSaveSong: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenVerify: (String) -> Unit,
    onRetry: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {

        when (lyricsState) {
            is LyricsUiState.Loading -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = lyricsState.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Loading lyrics from Genius...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            is LyricsUiState.Loaded -> {
                val song = lyricsState.song
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("song_header_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onSaveSong,
                                enabled = !isSavedCurrent,
                                modifier = Modifier.testTag("save_song_button")
                            ) {
                                Icon(
                                    imageVector = if (isSavedCurrent) Icons.Default.CheckCircle else Icons.Default.BookmarkAdd,
                                    contentDescription = if (isSavedCurrent) "Saved" else "Save to library",
                                    tint = if (isSavedCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onCopyLyrics,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .height(36.dp)
                                    .testTag("copy_lyrics_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Copy", fontSize = 13.sp)
                            }

                            OutlinedButton(
                                onClick = { onOpenUrl(song.geniusUrl) },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .height(36.dp)
                                    .testTag("genius_page_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Genius", fontSize = 13.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Option to include title when copying + compact text resize controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { onToggleIncludeTitle(!includeTitleOnCopy) }
                                    .testTag("include_title_toggle"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = includeTitleOnCopy,
                                    onCheckedChange = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Include title on copy",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(width = 34.dp, height = 28.dp)
                                                .clickable(onClick = onDecreaseFontSize)
                                                .testTag("decrease_font_button"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "A-",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = "${lyricsFontSizeSp}sp",
                                            modifier = Modifier
                                                .padding(horizontal = 4.dp)
                                                .testTag("font_size_label"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(width = 34.dp, height = 28.dp)
                                                .clickable(onClick = onIncreaseFontSize)
                                                .testTag("increase_font_button"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "A+",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lyrics_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    val bodyStyle = lyricsBodyTextStyle(lyricsFontSizeSp)
                    val blankLineHeight = with(LocalDensity.current) { (lyricsFontSizeSp * 1.4f).sp.toDp() }
                    val blocks = parseLyricBlocks(song.lyrics)
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        blocks.forEachIndexed { index, block ->
                            when (block) {
                                is LyricBlock.SectionTag -> {
                                    if (index > 0) {
                                        Spacer(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(blankLineHeight)
                                                .testTag("paragraph_spacer")
                                        )
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = block.tag,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                                is LyricBlock.Stanza -> {
                                    if (index > 0 && blocks[index - 1] is LyricBlock.Stanza) {
                                        Spacer(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(blankLineHeight)
                                                .testTag("paragraph_spacer")
                                        )
                                    }
                                    Text(
                                        text = block.text,
                                        style = bodyStyle
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is LyricsUiState.CloudflareBlocked -> {
                ErrorOrVerifyCard(
                    title = "${lyricsState.title} — Verification Required",
                    message = lyricsState.message,
                    primaryLabel = "Verify Genius",
                    onPrimaryClick = { onOpenVerify(lyricsState.verifyUrl) },
                    secondaryLabel = "Open Page",
                    onSecondaryClick = { onOpenUrl(lyricsState.verifyUrl) }
                )
            }

            is LyricsUiState.Error -> {
                ErrorOrVerifyCard(
                    title = lyricsState.title.ifBlank { "Failed to Load Lyrics" },
                    message = lyricsState.message,
                    primaryLabel = "Retry",
                    onPrimaryClick = onRetry,
                    secondaryLabel = "Open Genius Page",
                    onSecondaryClick = { onOpenUrl(lyricsState.geniusUrl) }
                )
            }

            LyricsUiState.Empty -> Unit
        }
    }
}

@Composable
fun ErrorOrVerifyCard(
    title: String,
    message: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String?,
    onSecondaryClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("error_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPrimaryClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) {
                    Text(primaryLabel, fontSize = 12.sp)
                }
                if (secondaryLabel != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Text(secondaryLabel, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
