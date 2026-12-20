package com.example.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

private const val TAG = "LyricsNotifListener"

class LyricsNotificationListenerService : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null
    private val registeredCallbacks = mutableMapOf<MediaController, MediaController.Callback>()

    private val activeSessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        syncMediaControllers(controllers.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        MediaPlaybackTracker.setListenerConnected(true)
        try {
            // 1. Check active media sessions immediately
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            sessionManager = manager
            val componentName = ComponentName(this, LyricsNotificationListenerService::class.java)
            manager?.addOnActiveSessionsChangedListener(activeSessionsListener, componentName)
            val controllers = manager?.getActiveSessions(componentName).orEmpty()
            syncMediaControllers(controllers)

            // 2. Also scan existing active notifications as fallback
            if (MediaPlaybackTracker.currentTrack.value == null) {
                activeNotifications?.forEach { sbn ->
                    MediaPlaybackTracker.extractFromNotification(sbn)?.let { track ->
                        MediaPlaybackTracker.updateTrack(track)
                        return@forEach
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing listener on connect", e)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        MediaPlaybackTracker.setListenerConnected(false)
        cleanupSessionCallbacks()
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(activeSessionsListener)
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        // Prefer MediaSession if active, otherwise extract directly from notification extras
        val refreshed = MediaPlaybackTracker.refreshFromSystem(this)
        if (refreshed == null) {
            MediaPlaybackTracker.extractFromNotification(sbn)?.let { track ->
                MediaPlaybackTracker.updateTrack(track)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        val current = MediaPlaybackTracker.currentTrack.value
        if (current != null && current.sourcePackage == sbn.packageName) {
            MediaPlaybackTracker.refreshFromSystem(this)
        }
    }

    private fun syncMediaControllers(controllers: List<MediaController>) {
        cleanupSessionCallbacks()
        controllers.forEach { controller ->
            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    MediaPlaybackTracker.extractFromMediaController(controller)?.let {
                        MediaPlaybackTracker.updateTrack(it)
                    }
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    MediaPlaybackTracker.extractFromMediaController(controller)?.let {
                        MediaPlaybackTracker.updateTrack(it)
                    }
                }
            }
            registeredCallbacks[controller] = callback
            controller.registerCallback(callback)
        }

        val tracks = controllers.mapNotNull { MediaPlaybackTracker.extractFromMediaController(it) }
        val active = tracks.firstOrNull { it.isPlaying } ?: tracks.firstOrNull()
        if (active != null) {
            MediaPlaybackTracker.updateTrack(active)
        }
    }

    private fun cleanupSessionCallbacks() {
        registeredCallbacks.forEach { (controller, callback) ->
            try {
                controller.unregisterCallback(callback)
            } catch (_: Exception) {
            }
        }
        registeredCallbacks.clear()
    }
}
