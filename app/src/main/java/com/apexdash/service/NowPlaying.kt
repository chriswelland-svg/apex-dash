package com.apexdash.service

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
import com.apexdash.ApexApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The song on the Drive screen. */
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
 * What's playing on the head unit (Spotify, YouTube Music, the radio app...), for the Drive
 * screen's music tile. Reading the song needs notification access; the buttons work without it,
 * by sending the same media keys a steering-wheel remote does.
 */
class NowPlayingSource(private val context: Context) {
    private val _access = MutableStateFlow(false)
    private val _state = MutableStateFlow<NowPlaying?>(null)
    val access: StateFlow<Boolean> = _access
    val state: StateFlow<NowPlaying?> = _state

    private val main = Handler(Looper.getMainLooper())
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var listening = false
    private var artSource: Bitmap? = null
    private var artScaled: ImageBitmap? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    /** Re-checks access (the user may have just granted it in Settings) and the active players. */
    fun refresh() {
        main.post {
            val granted = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            _access.value = granted
            if (!granted) {
                drop()
                return@post
            }
            val m = manager ?: context.getSystemService(MediaSessionManager::class.java).also { manager = it }
            try {
                if (!listening) {
                    m.addOnActiveSessionsChangedListener(sessionsListener, component, main)
                    listening = true
                }
                pick(m.getActiveSessions(component))
            } catch (e: SecurityException) {
                _access.value = false
                drop()
            }
        }
    }

    fun playPause() {
        val c = controller
        when {
            c == null -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            c.playbackState?.state == PlaybackState.STATE_PLAYING -> c.transportControls.pause()
            else -> c.transportControls.play()
        }
    }

    fun next() {
        controller?.transportControls?.skipToNext() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        controller?.transportControls?.skipToPrevious() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun mediaKey(code: Int) {
        val now = SystemClock.uptimeMillis()
        audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio?.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun pick(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        publish()
    }

    private fun drop() {
        controller?.unregisterCallback(callback)
        controller = null
        if (listening) {
            try {
                manager?.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
            }
            listening = false
        }
        _state.value = null
    }

    private fun publish() {
        val c = controller
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || md == null || title.isNullOrBlank()) {
            _state.value = null
            return
        }
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val bitmap = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        _state.value = NowPlaying(
            title = title,
            artist = artist,
            app = appName(c.packageName),
            art = scaled(bitmap),
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
    }

    /** Album art at a size the tile needs (players often hand over full-size covers). */
    private fun scaled(b: Bitmap?): ImageBitmap? {
        if (b == null) return null
        if (b === artSource) return artScaled
        val max = 256
        val s = if (b.width > max || b.height > max) {
            val k = max.toFloat() / maxOf(b.width, b.height)
            Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        } else b
        artSource = b
        artScaled = s.asImageBitmap()
        return artScaled
    }

    private fun appName(pkg: String): String? = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        null
    }
}
