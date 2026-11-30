package com.apexdash.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Spoken callouts through Android's text-to-speech. Speaks on the navigation-guidance stream and
 * asks the music to duck while it talks, like a sat-nav instruction, then lets it come back up.
 * The engine starts on first use; [onUnavailable] fires if the head unit has no voice installed.
 */
class Voice(private val context: Context, private val onUnavailable: () -> Unit) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private val queue = ArrayDeque<String>()
    private val speaking = AtomicInteger(0)
    private var seq = 0
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()

    fun say(text: String) {
        if (failed) {
            onUnavailable()
            return
        }
        val t = tts
        if (t == null) {
            enqueue(text)
            start()
            return
        }
        if (!ready) enqueue(text) else speak(t, text)
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
        abandon()
    }

    private fun enqueue(text: String) {
        queue.addLast(text)
        while (queue.size > 3) queue.removeFirst()
    }

    private fun start() {
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts
            if (status != TextToSpeech.SUCCESS || t == null) {
                failed = true
                tts = null
                queue.clear()
                onUnavailable()
                return@TextToSpeech
            }
            t.setAudioAttributes(attributes)
            if (t.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE) t.language = Locale.US
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) = finished()
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finished()
                override fun onError(utteranceId: String?, errorCode: Int) = finished()
            })
            ready = true
            while (queue.isNotEmpty()) speak(t, queue.removeFirst())
        }
    }

    private fun speak(t: TextToSpeech, text: String) {
        if (speaking.getAndIncrement() == 0) audio?.requestAudioFocus(focus)
        if (t.speak(text, TextToSpeech.QUEUE_ADD, null, "apex-${++seq}") != TextToSpeech.SUCCESS) finished()
    }

    private fun finished() {
        if (speaking.decrementAndGet() <= 0) {
            speaking.set(0)
            abandon()
        }
    }

    private fun abandon() {
        audio?.abandonAudioFocusRequest(focus)
    }
}
