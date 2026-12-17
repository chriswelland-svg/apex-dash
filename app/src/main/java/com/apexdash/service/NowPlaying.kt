package com.apexdash.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
import com.apexdash.ApexApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The song NOW PLAYING shows. */
data class NowPlaying(
    val title: String,
    val artist: String?,
    val app: String?,
    val art: ImageBitmap?,
    val playing: Boolean,
)

/**
 * Android only lets an app see other apps' media sessions if the user grants it notification
 * access, and the grant is tied to a notification listener service. This one exists just for
 * that: it reads no notifications.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        (application as? ApexApp)?.nowPlaying?.refresh()
    }
}

/**
 * What's playing on the head unit (Spotify, YouTube Music, the radio app...), for the NOW PLAYING
 * widget, and only while a page has it. Reading the song needs notification access; the buttons
 * work without it, by sending the same media keys a steering-wheel remote does. Main thread only.
 */
class NowPlayingSource(private val context: Context) {
    private val _access = MutableStateFlow(false)
    private val _state = MutableStateFlow<NowPlaying?>(null)
    val access: StateFlow<Boolean> = _access
    val state: StateFlow<NowPlaying?> = _state

    private val main = Handler(Looper.getMainLooper())
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    private var on = false
    private var listening = false
    private var players = emptyList<Player>()
    /** The player on show. It stays when it's paused, until another one starts. */
    private var current: Player? = null

    /** Starts or stops following what's playing. */
    fun setOn(value: Boolean) {
        if (value == on) return
        on = value
        if (value) refresh() else drop()
    }

    /** Re-checks access (the user may have just granted it in Android's settings) and the active players. */
    fun refresh() {
        if (!on) return
        val granted = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        _access.value = granted
        if (!granted) {
            drop()
            return
        }
        try {
            if (!listening) {
                manager.addOnActiveSessionsChangedListener(sessionsListener, component, main)
                listening = true
            }
            watch(manager.getActiveSessions(component))
        } catch (e: SecurityException) {
            _access.value = false
            drop()
        }
    }

    /** Opens Android's notification access page, at Apex's own switch where it can. False if there isn't one. */
    fun openAccess(): Boolean {
        val pages = buildList {
            if (Build.VERSION.SDK_INT >= 30) {
                add(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString()),
                )
            }
            add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        return pages.any { page ->
            try {
                context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) {
                false
            }
        }
    }

    fun playPause() {
        val c = current
        when {
            c == null -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            c.playing -> c.controller.transportControls.pause()
            else -> c.controller.transportControls.play()
        }
    }

    fun next() {
        current?.controller?.transportControls?.skipToNext() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        current?.controller?.transportControls?.skipToPrevious() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun mediaKey(code: Int) {
        val now = SystemClock.uptimeMillis()
        audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    /**
     * Follows every open player, not just the one on show: Android says when players open and close,
     * but not when one that was already open takes over from another.
     */
    private fun watch(sessions: List<MediaController>) {
        val known = players.associateBy { it.token }
        val next = sessions.map { known[it.sessionToken] ?: Player(it) }
        players.filter { it !in next }.forEach { it.stop() }
        players = next
        publish()
    }

    private fun publish() {
        val shown = players.firstOrNull { it.playing } ?: players.firstOrNull { it === current } ?: players.firstOrNull()
        current = shown
        _state.value = shown?.song()
    }

    private fun drop() {
        players.forEach { it.stop() }
        players = emptyList()
        current = null
        if (listening) {
            manager.removeOnActiveSessionsChangedListener(sessionsListener)
            listening = false
        }
        _state.value = null
    }

    /** One app's player: its song and whether it's playing, kept up to date by the app itself. */
    private inner class Player(val controller: MediaController) : MediaController.Callback() {
        val token: MediaSession.Token = controller.sessionToken
        var playing = isPlaying(controller.playbackState)
            private set
        private val app = appName(controller.packageName)
        private var title: String? = null
        private var artist: String? = null
        private var art: ImageBitmap? = null

        init {
            read(controller.metadata)
            controller.registerCallback(this, main)
        }

        fun stop() = controller.unregisterCallback(this)

        /** Null with nothing to show. A radio app that gives no title shows as its own name while it plays. */
        fun song(): NowPlaying? {
            val name = title ?: app.takeIf { playing } ?: return null
            return NowPlaying(name, artist, app, art, playing)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            read(metadata)
            publish()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val now = isPlaying(state)
            if (now == playing) return
            playing = now
            publish()
        }

        override fun onSessionDestroyed() {
            players = players - this
            stop()
            publish()
        }

        private fun read(md: MediaMetadata?) {
            fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> md?.getString(k)?.takeIf { it.isNotBlank() } }
            title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            art = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                .firstNotNullOfOrNull { md?.getBitmap(it) }?.let { scaled(it) }
        }
    }

    /** Between songs a player buffers for a moment: that still counts, so the button doesn't flicker. */
    private fun isPlaying(s: PlaybackState?) = s?.state == PlaybackState.STATE_PLAYING || s?.state == PlaybackState.STATE_BUFFERING

    /** Album art no bigger than the widget ever shows it (players often hand over full-size covers). */
    private fun scaled(b: Bitmap): ImageBitmap {
        val k = MAX_ART_PX.toFloat() / maxOf(b.width, b.height)
        if (k >= 1f) return b.asImageBitmap()
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).asImageBitmap()
    }

    private fun appName(pkg: String): String? = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val MAX_ART_PX = 512
    }
}
