package net.tspigot.radio.util

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.util.Log
import net.tspigot.radio.data.ChatMessage
import java.util.Locale

class ChatTtsHelper(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var initialized = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            tts?.setAudioAttributes(audioAttributes)

            val result = tts?.setLanguage(Locale.getDefault())
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
            initialized = true
        } else {
            Log.w("ChatTtsHelper", "TTS Initialization failed with status: $status")
        }
    }

    fun speakMessage(message: ChatMessage) {
        if (!initialized) return
        val textToSpeak = message.text
        if (textToSpeak.isBlank()) return

        tts?.speak(textToSpeak, TextToSpeech.QUEUE_ADD, null, message.id)
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        initialized = false
    }
}
