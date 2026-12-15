package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Build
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
    private val cbError: (String) -> Unit,
    private val cbListening: (Boolean) -> Unit = {}
) {
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) cbError("موتور تبدیل متن به گفتار گوشی آماده نشد.")
        }
    }

    fun listen() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        ) {
            cbError("تشخیص گفتار آفلاین روی سرویس گفتار این گوشی در دسترس نیست؛ هیچ سرویس آنلاین جایگزین نمی‌شود.")
            return
        }
        stopSpeaking()
        try {
            rec?.destroy()
            rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) { cbListening(true) }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(b: Bundle?) {}
                    override fun onEvent(t: Int, b: Bundle?) {}
                    override fun onError(e: Int) {
                        cbListening(false)
                        val failed = rec
                        rec = null
                        runCatching { failed?.destroy() }
                        cbError(when (e) {
                            6, 7 -> "چیزی نشنیدم؛ دوباره امتحان کن."
                            9 -> "مجوز میکروفون لازم است."
                            12, 13 -> "مدل آفلاین تشخیص گفتار برای زبان انتخاب‌شده نصب یا پشتیبانی نمی‌شود."
                            else -> "خطای تشخیص گفتار آفلاین ($e)."
                        })
                    }
                    override fun onResults(b: Bundle?) {
                        cbListening(false)
                        val completed = rec
                        rec = null
                        runCatching { completed?.destroy() }
                        val spoken = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (spoken.isNullOrBlank()) cbError("صدایی تشخیص داده نشد.")
                        else cbText(spoken)
                    }
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            rec?.startListening(intent)
        } catch (e: Exception) {
            cbError("شروع تشخیص صدای آفلاین ناموفق بود: ${e.message ?: "خطای ناشناخته"}")
            runCatching { rec?.destroy() }
            rec = null
        }
    }

    fun stopListening() {
        cbListening(false)
        val active = rec
        rec = null
        runCatching { active?.cancel() }
        runCatching { active?.destroy() }
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        AvatarState.speaking = false
    }

    fun speak(text: String, finished: () -> Unit) {
        val engine = tts
        val done = { AvatarState.speaking = false; finished() }
        if (engine == null || !ready) {
            cbError("موتور صدای جارویس هنوز آماده نیست.")
            done()
            return
        }
        val locale = Locale.forLanguageTag(lang)
        try {
            val offlineVoice = engine.voices?.firstOrNull {
                it.locale.language == locale.language && !it.isNetworkConnectionRequired
            }
            if (offlineVoice == null) {
                cbError("صدای آفلاین این زبان روی گوشی نصب نیست؛ بسته صدای آفلاین فارسی را در تنظیمات گفتار نصب کن.")
                done()
                return
            }
            engine.voice = offlineVoice
            val languageStatus = engine.setLanguage(locale)
            if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                cbError("زبان گفتار آفلاین روی گوشی پشتیبانی نمی‌شود.")
                done()
                return
            }
            engine.setPitch(1.0f)
            engine.setSpeechRate(0.94f)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { AvatarState.speaking = true }
                override fun onDone(id: String?) { done() }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { done() }
            })
            AvatarState.speaking = true
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-${System.currentTimeMillis()}")
            if (result == TextToSpeech.ERROR) {
                cbError("موتور صدای آفلاین نتوانست پاسخ را پخش کند.")
                done()
            }
        } catch (e: Exception) {
            cbError("خطا در پخش صدای آفلاین: ${e.message ?: "خطای ناشناخته"}")
            done()
        }
    }

    fun destroy() {
        runCatching { rec?.destroy() }
        runCatching { tts?.shutdown() }
        rec = null
        tts = null
        cbListening(false)
        AvatarState.speaking = false
    }
}