package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class VoiceIO(
    private val ctx: Context,
    var lang: String,
    private val cbText: (String) -> Unit,
    private val cbError: (String) -> Unit
) {
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ready = false

    init { tts = TextToSpeech(ctx) { ready = it == TextToSpeech.SUCCESS } }

    fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { cbError("تشخیص گفتار روی این گوشی نیست"); return }
        stopSpeaking()
        rec?.destroy()
        rec = SpeechRecognizer.createSpeechRecognizer(ctx).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
                override fun onError(e: Int) {
                    cbError(when (e) {
                        6, 7 -> "چیزی نشنیدم، دوباره بگو"
                        9 -> "مجوز میکروفون لازم است"
                        1, 2 -> "سرویس تشخیص گفتار پاسخ نداد؛ اتصال یا سرویس گفتار گوشی را بررسی کن."
                        12 -> "سرویس تشخیص گفتار گوشی زبان انتخاب‌شده (فارسی) را پشتیبانی نمی‌کند. پشتیبانی فارسی را در سرویس گفتار گوشی بررسی کن."
                        13 -> "بستهٔ زبان فارسی برای تشخیص گفتار در دسترس نیست."
                        else -> "خطای تشخیص صدا ($e)"
                    })
                }
                override fun onResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t.isNullOrBlank()) cbError("نشنیدم") else cbText(t)
                }
            })
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        rec?.startListening(i)
    }

    fun stopListening() { rec?.cancel() }
    fun stopSpeaking() { tts?.stop(); AvatarState.speaking = false }

    fun speak(text: String, finished: () -> Unit) {
        val t = tts
        val done = { AvatarState.speaking = false; finished() }
        if (t == null || !ready) { done(); return }
        val r = t.setLanguage(Locale.forLanguageTag(lang))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            cbError("صدای این زبان روی گوشی نصب نیست (تنظیمات > Text-to-speech)")
            done(); return
        }
        t.setPitch(1.0f)
        t.setSpeechRate(0.94f)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { AvatarState.speaking = true }
            override fun onDone(id: String?) { done() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { done() }
        })
        AvatarState.speaking = true
        val result = t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-${System.currentTimeMillis()}")
        if (result == TextToSpeech.ERROR) done()
    }

    fun destroy() { rec?.destroy(); tts?.shutdown(); AvatarState.speaking = false }
}
