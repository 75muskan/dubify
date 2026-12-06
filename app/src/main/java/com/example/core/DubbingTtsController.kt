package com.example.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.data.model.SubtitleCue
import java.util.Locale

private const val TAG = "DubbingTtsController"

class DubbingTtsController(context: Context) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var currentLocale: Locale = Locale("hi", "IN")
    private var lastSpokenIndex: Int = -1

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                applyLanguage(currentLocale)
            } else {
                Log.w(TAG, "TextToSpeech init failed with status=$status")
            }
        }
    }

    fun setTargetLanguage(targetLanguage: TargetLanguage) {
        currentLocale = targetLanguage.ttsLocale
        if (isReady) {
            applyLanguage(currentLocale)
        }
    }

    private fun applyLanguage(locale: Locale) {
        val engine = tts ?: return
        val res = engine.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fallback gracefully to Indian English or US English so TTS never fails silently
            val fallback = if (locale.country == "IN") Locale("en", "IN") else Locale.US
            val fallbackRes = engine.setLanguage(fallback)
            Log.w(TAG, "Locale $locale unavailable ($res), fallback=$fallback ($fallbackRes)")
        }
    }

    fun onPlaybackPosition(
        positionMs: Long,
        isPlaying: Boolean,
        dubbingEnabled: Boolean,
        speechRate: Float,
        cues: List<SubtitleCue>
    ) {
        if (!isPlaying || !dubbingEnabled || !isReady) {
            if (!isPlaying || !dubbingEnabled) {
                if (tts?.isSpeaking == true) {
                    tts?.stop()
                }
            }
            return
        }

        val activeCue = cues.firstOrNull { positionMs in it.startMs..it.endMs } ?: return
        if (activeCue.index != lastSpokenIndex) {
            lastSpokenIndex = activeCue.index
            tts?.setSpeechRate(speechRate.coerceIn(0.75f, 1.5f))
            tts?.speak(
                activeCue.translatedText,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "dubify_cue_${activeCue.index}"
            )
        }
    }

    fun speakSingleCue(cue: SubtitleCue, speechRate: Float) {
        if (!isReady) return
        lastSpokenIndex = cue.index
        tts?.setSpeechRate(speechRate.coerceIn(0.75f, 1.5f))
        tts?.speak(
            cue.translatedText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "dubify_cue_${cue.index}"
        )
    }

    fun resetCueTracking() {
        lastSpokenIndex = -1
        tts?.stop()
    }

    fun stop() {
        tts?.stop()
    }

    fun release() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isReady = false
    }
}
