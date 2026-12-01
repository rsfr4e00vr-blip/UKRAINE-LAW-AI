package com.ukrainelaw.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * Uses the best available Ukrainian TTS voice. Prefer a voice whose engine name
 * identifies it as feminine; if the engine exposes no gender metadata, use a
 * gentle pitch/rate as a fallback. The actual voice inventory depends on the
 * speech engine and installed language packs on the device.
 */
class Speaker(context: Context) {
    private var ready = false
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            val engine = tts ?: return@TextToSpeech
            val ukrainian = Locale("uk", "UA")
            var languageResult = engine.setLanguage(ukrainian)
            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                languageResult = engine.setLanguage(Locale("uk"))
            }
            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }

            val preferredLocale = engine.voice?.locale ?: ukrainian
            val voices = engine.voices.orEmpty()
            val matching = voices.filter { it.locale.language == preferredLocale.language }
            val female = matching.firstOrNull { voice ->
                val name = voice.name.lowercase(Locale.ROOT)
                listOf("female", "woman", "жен", "girl").any(name::contains)
            }
            if (female != null) {
                engine.voice = female
                engine.setPitch(1.04f)
            } else {
                // Android TTS does not expose a standard voice-gender field.
                // A slightly higher, calm pitch is the fallback when names are opaque.
                engine.setPitch(1.12f)
            }
            engine.setSpeechRate(0.96f)
            ready = true
        }
    }

    fun speak(text: String) {
        if (ready && text.isNotBlank()) {
            tts?.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "answer")
        }
    }

    fun stop() { tts?.stop() }
    fun shutdown() { tts?.stop(); tts?.shutdown(); tts = null; ready = false }
}
