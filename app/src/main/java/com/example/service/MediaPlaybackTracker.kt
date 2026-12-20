package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "MediaPlaybackTracker"

data class MediaTrackInfo(
    val title: String,
    val artist: String,
    val sourcePackage: String = "",
    val isPlaying: Boolean = true
) {
    val dedupKey: String
        get() = "${artist.trim().lowercase()}|${title.trim().lowercase()}"

    fun toSearchQuery(): String {
        return if (artist.isNotBlank() && !artist.equals("Unknown Artist", ignoreCase = true)) {
            "$artist $title"
        } else {
            title
        }
    }
}

object MediaPlaybackTracker {
    private val _currentTrack = MutableStateFlow<MediaTrackInfo?>(null)
    val currentTrack: StateFlow<MediaTrackInfo?> = _currentTrack.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    fun isNotificationAccessEnabled(context: Context): Boolean {
        return try {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            if (enabledPackages.contains(context.packageName)) {
                return true
            }
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            flat?.split(":")?.any { componentStr ->
                ComponentName.unflattenFromString(componentStr)?.packageName == context.packageName
            } == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check notification listener status", e)
            false
        }
    }

    fun updateTrack(track: MediaTrackInfo?) {
        if (track == null) {
            _currentTrack.value = null
            return
        }
        val cleanTitle = track.title.trim()
        if (cleanTitle.isEmpty()) return

        val cleanArtist = track.artist.trim()
        val normalized = track.copy(title = cleanTitle, artist = cleanArtist)
        if (_currentTrack.value?.dedupKey != normalized.dedupKey ||
            _currentTrack.value?.isPlaying != normalized.isPlaying
        ) {
            _currentTrack.value = normalized
        }
    }

    fun extractFromNotification(sbn: StatusBarNotification): MediaTrackInfo? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null

        val isMediaNotification = isMediaStyleNotification(notification, sbn.packageName)
        if (!isMediaNotification) return null

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val rawSubText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        if (rawTitle.isBlank()) return null

        val artist = when {
            rawText.isNotBlank() -> rawText
            rawSubText.isNotBlank() -> rawSubText
            else -> ""
        }

        return MediaTrackInfo(
            title = rawTitle,
            artist = artist,
            sourcePackage = sbn.packageName.orEmpty(),
            isPlaying = true
        )
    }

    private fun isMediaStyleNotification(notification: Notification, packageName: String?): Boolean {
        val extras = notification.extras
        if (extras != null) {
            if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true
            @Suppress("DEPRECATION")
            if (extras.get("android.mediaSession") != null) return true
            val template = extras.getCharSequence(Notification.EXTRA_TEMPLATE)?.toString().orEmpty()
            if (template.contains("MediaStyle", ignoreCase = true)) return true
        }
        if (notification.category == Notification.CATEGORY_TRANSPORT) return true

        val pkg = packageName.orEmpty().lowercase()
        return pkg.contains("spotify") ||
            pkg.contains("youtube.music") ||
            pkg.contains("apple.music") ||
            pkg.contains("soundcloud") ||
            pkg.contains("deezer") ||
            pkg.contains("tidal") ||
            pkg.contains("pandora") ||
            pkg.contains("poweramp") ||
            pkg.contains("musicolet") ||
            pkg.contains("vlc")
    }

    fun extractFromMediaController(controller: MediaController): MediaTrackInfo? {
        val metadata = controller.metadata ?: return null
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.trim()
            ?: return null
        if (title.isBlank()) return null

        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.trim()
            ?: metadata.getString(MediaMetadata.METADATA_KEY_AUTHOR)?.trim()
            ?: ""

        val state = controller.playbackState?.state
        val isPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING

        return MediaTrackInfo(
            title = title,
            artist = artist,
            sourcePackage = controller.packageName.orEmpty(),
            isPlaying = isPlaying
        )
    }

    fun refreshFromSystem(context: Context): MediaTrackInfo? {
        if (!isNotificationAccessEnabled(context)) return null
        return try {
            val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return _currentTrack.value
            val componentName = ComponentName(context, LyricsNotificationListenerService::class.java)
            val controllers = sessionManager.getActiveSessions(componentName)

            val parsedTracks = controllers.mapNotNull { extractFromMediaController(it) }
            val preferred = parsedTracks.firstOrNull { it.isPlaying } ?: parsedTracks.firstOrNull()
            if (preferred != null) {
                updateTrack(preferred)
                preferred
            } else {
                _currentTrack.value
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing notification listener permission for MediaSessionManager", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Error querying active media sessions", e)
            null
        }
    }
}
