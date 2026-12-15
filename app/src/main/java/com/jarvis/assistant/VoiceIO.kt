package com.jarvis.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class VoiceIO(
    private val ctx: Context,
    var lang: String,
    private val cbText: (String) -> Unit,
    private val cbError: (String) -> Unit,
    private val cbListening: (Boolean) -> Unit = {}
) {
    private var speechService: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())
    private val listening = AtomicBoolean(false)
    @Volatile private var cancelled = false

    init {
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) cbError("موتور تبدیل متن به گفتار گوشی آماده نشد.")
        }
    }

    fun listen() {
        if (!VoskModelStore.isInstalled(ctx)) {
            cbError("مدل فارسی Vosk نصب نشده است؛ از تنظیمات پوشه مدل را وارد کن.")
            return
        }
        stopSpeaking()
        stopListening()
        cancelled = false
        listening.set(true)
        cbListening(true)
        Thread {
            try {
                val model = VoskModelStore.load(ctx)
                val rec = Recognizer(model, 16000.0f)
                val service = SpeechService(rec, 16000.0f)
                recognizer = rec
                speechService = service
                service.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String) = Unit
                    override fun onResult(hypothesis: String) {
                        val spoken = parseText(hypothesis)
                        if (spoken.isNotBlank()) finishWithText(spoken)
                    }
                    override fun onFinalResult(hypothesis: String) {
                        val spoken = parseText(hypothesis)
                        if (spoken.isNotBlank()) finishWithText(spoken)
                        else finishWithError("صدایی تشخیص داده نشد؛ دوباره امتحان کن.")
                    }
                    override fun onError(exception: Exception) {
                        finishWithError("خطای موتور Vosk: ${exception.message ?: "میکروفون در دسترس نیست."}")
                    }
                    override fun onTimeout() {
                        finishWithError("زمان شنیدن تمام شد؛ دوباره امتحان کن.")
                    }
                })
            } catch (e: Exception) {
                finishWithError("راه‌اندازی تشخیص گفتار فارسی ناموفق بود: ${e.message ?: "خطای ناشناخته"}")
            }
        }.start()
    }

    private fun parseText(json: String): String =
        runCatching { JSONObject(json).optString("text").trim() }.getOrDefault("")

    private fun finishWithText(text: String) {
        if (!listening.compareAndSet(true, false) || cancelled) return
        main.post {
            cbListening(false)
            cleanupRecognition()
            if (!cancelled) cbText(text)
        }
    }

    private fun finishWithError(message: String) {
        if (!listening.compareAndSet(true, false) || cancelled) return
        main.post {
            cbListening(false)
            cleanupRecognition()
            if (!cancelled) cbError(message)
        }
    }

    private fun cleanupRecognition() {
        val service = speechService
        val rec = recognizer
        speechService = null
        recognizer = null
        runCatching { service?.cancel() }
        runCatching { service?.shutdown() }
        runCatching { rec?.close() }
    }

    fun stopListening() {
        cancelled = true
        listening.set(false)
        cbListening(false)
        cleanupRecognition()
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
        stopListening()
        runCatching { tts?.shutdown() }
        tts = null
        cbListening(false)
        AvatarState.speaking = false
    }
}
