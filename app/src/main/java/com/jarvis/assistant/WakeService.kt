package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class WakeService : Service() {
    companion object {
        @Volatile var instance: WakeService? = null
        const val ACTION_STOP = "com.jarvis.assistant.STOP"
        private val WAKE = listOf("جارویس", "جاروس", "جارویز", "جاریس", "جاریوس", "جاورس", "چارویس", "jarvis")
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: SharedPreferences
    private lateinit var store: Memory
    private lateinit var actions: Actions
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsOk = false
    private var active = false
    private var speaking = false
    private var thinking = false
    private var paused = false
    private var failCount = 0
    private var prevAlarmVol = -1
    private var pendingConfirm: Pending? = null
    private var avatar: AvatarView? = null
    private var avatarWanted = false
    private var wm: WindowManager? = null
    private var muted = false
    private val restart = Runnable { startRec() }
    private val speakGuard = Runnable {
        if (speaking) { speaking = false; AvatarState.speaking = false; afterSpeech() }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = getSharedPreferences("jarvis_prefs", MODE_PRIVATE)
        store = Memory(this)
        actions = Actions(this)

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("jarvis_wake", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "jarvis_wake")
            .setContentTitle("جارویس در حال گوش دادن است")
            .setContentText("دستور بده قربان...")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_delete, "خاموش کردن", stopPi).build())
            .build()
        ServiceCompat.startForeground(
            this, 2, n,
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        )

        tts = TextToSpeech(this) { st ->
            main.post {
                if (st == TextToSpeech.SUCCESS) setupVoice()
                restartSoon(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    fun pause() { paused = true; stopRec(); setMute(false); hideAvatar() }
    fun resume() {
        paused = false
        if (avatarWanted) showAvatar()
        if (!speaking && !thinking) restartSoon(600)
    }

    private fun setMute(on: Boolean) {
        if (muted == on) return
        muted = on
        val am = getSystemService(AudioManager::class.java)
        val d = if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        for (s in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
            runCatching { am.adjustStreamVolume(s, d, 0) }
        }
    }

    private fun setupVoice() {
        val t = tts ?: return
        val loc = Locale.forLanguageTag(prefs.getString("lang", "fa-IR") ?: "fa-IR")
        val r = t.setLanguage(loc)
        ttsOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        t.setPitch(0.85f)
        t.setSpeechRate(0.93f)
        runCatching {
            t.voices?.filter { it.locale.language == loc.language }?.maxByOrNull { it.quality }?.let { t.setVoice(it) }
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { 
                AvatarState.speaking = true
                avatar?.invalidate() // آپدیت کردن افکت عکس
            }
            override fun onDone(id: String?) { main.post { spoken(id) } }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { main.post { spoken(id) } }
        })
    }

    private fun armGuard() { main.removeCallbacks(speakGuard); main.postDelayed(speakGuard, 40000) }

    private fun speak(text: String) {
        if (!ttsOk) { afterSpeech(); return }
        speaking = true
        stopRec()
        armGuard()
        main.postDelayed({
            setMute(false)
            AvatarState.speaking = true
            avatar?.invalidate() // آپدیت کردن افکت عکس
            val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u")
            if (res != TextToSpeech.SUCCESS) { speaking = false; AvatarState.speaking = false; afterSpeech() }
        }, 300)
    }

    private fun spoken(id: String?) {
        if (id != null && id.startsWith("L")) {
            if (id != "L5") return
            if (prevAlarmVol >= 0) runCatching {
                getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, prevAlarmVol, 0)
            }
            prevAlarmVol = -1
        }
        main.removeCallbacks(speakGuard)
        speaking = false
        AvatarState.speaking = false
        avatar?.invalidate() // آپدیت کردن افکت عکس
        afterSpeech()
    }

    private fun afterSpeech() {
        if (!avatarWanted) hideAvatar()
        restartSoon(300)
    }

    private fun loudHere() {
        if (!ttsOk) { restartSoon(); return }
        stopRec()
        speaking = true
        armGuard()
        val am = getSystemService(AudioManager::class.java)
        prevAlarmVol = runCatching { am.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrDefault(-1)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        val p = Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM) }
        for (i in 1..5) {
            tts?.speak("من اینجام قربان", if (i == 1) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, p, "L$i")
        }
    }

    private fun restartSoon(ms: Long = 500) { main.removeCallbacks(restart); main.postDelayed(restart, ms) }

    private fun stopRec() {
        main.removeCallbacks(restart)
        val r = rec
        rec = null
        main.post { runCatching { r?.destroy() } }
    }

    private fun startRec() {
        if (paused || speaking || thinking) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        runCatching { rec?.destroy() }
        setMute(true)
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        rec = r
        r.setRecognitionListener(listener)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getString("lang", "fa-IR") ?: "fa-IR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        r.startListening(i)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
        override fun onError(e: Int) {
            if (e == 9) { stopSelf(); return }
            if (active && (e == 6 || e == 7)) {
                failCount++
                if (failCount >= 3) { endConversation("چیزی نشنیدم قربان. هر وقت خواستی صدام کن."); return }
            }
            restartSoon(if (e == 8) 1500 else 350)
        }
        override fun onResults(b: Bundle?) {
            val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
            if (list.isEmpty()) { restartSoon(); return }
            handleHeard(list)
        }
    }

    private fun norm(s: String) = s.lowercase().replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[\\s\\u200c.,!?؟،]"), "")

    private fun hasWake(n: String) = WAKE.any { n.contains(it) }

    private fun stripWake(s: String): String {
        var t = s.replace('ي', 'ی').replace('ك', 'ک')
        for (w in WAKE) t = t.replace(w, "", ignoreCase = true)
        return t
    }

    private fun isCome(s: String) = norm(s).let { it.startsWith("بیا") && it.length <= 9 }
    private fun isGo(s: String) = norm(s).let {
        (it.startsWith("برو") || it.startsWith("ناپدید")) && it.length <= 10
    }

    private fun handleHeard(list: List<String>) {
        val all = list.map { norm(it) }
        val wake = all.any { hasWake(it) }

        if ((active || wake) && all.any { it.contains("خاموش شو") || it.contains("خاموششو") }) { lockScreen(); return }

        if (!active) {
            if (!wake) { restartSoon(150); return }
            if (all.any { it.contains("کجایی") || it.contains("کجای") }) { loudHere(); return }
            
            val c = stripWake(list.first()).replace("سلام", "").trim()
            when {
                isCome(c) -> { avatarWanted = true; showAvatar(); startConversation("اینجام قربان.") }
                isGo(c) -> { avatarWanted = false; speak("چشم قربان.") }
                c.length < 2 -> startConversation(
                    if (all.any { it.contains("سلام") }) "سلام قربان، در خدمتم." else "بله قربان؟"
                )
                else -> { startConversation(null); processCommand(c) }
            }
            return
        }

        failCount = 0
        if (all.any { it.contains("پایانمکالمه") || it.contains("پایانگفتگو") || it.contains("قطعمکالمه") }) {
            endConversation(null); return
        }
        val cmd = stripWake(list.first()).trim()
        if (isCome(cmd)) { avatarWanted = true; showAvatar(); speak("اینجام قربان."); return }
        if (isGo(cmd)) { avatarWanted = false; active = false; pendingConfirm = null; speak("چشم قربان."); return }
        val p = pendingConfirm
        if (p != null) { answerConfirm(p, all); return }
        processCommand(list.first())
    }

    private fun startConversation(greet: String?) {
        active = true
        failCount = 0
        pendingConfirm = null
        if (greet != null) speak(greet) else stopRec()
    }

    private fun endConversation(msg: String?) {
        active = false
        avatarWanted = false
        pendingConfirm = null
        speak(msg ?: "به امید دیدار قربان.")
    }

    private fun answerConfirm(p: Pending, all: List<String>) {
        pendingConfirm = null
        val yesWords = listOf("بله", "آره", "اره", "تایید", "تأیید", "باشه", "انجامبده", "اوکی", "ok", "yes")
        val yes = all.any { s -> yesWords.any { s.contains(it) } }
        if (!yes) { speak("لغو شد."); return }
        val res = try {
            if (p.kind == "call") actions.call(p.number) else actions.sms(p.number, p.body ?: "")
        } catch (e: Exception) { false to (e.message ?: "خطا") }
        if (p.kind == "call" && res.first) { active = false; avatarWanted = false }
        speak(res.second)
    }

    private fun lockScreen() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val cn = ComponentName(this, AdminReceiver::class.java)
        active = false
        avatarWanted = false
        pendingConfirm = null
        if (dpm.isAdminActive(cn)) {
            speak("چشم قربان. شب بخیر.")
            main.postDelayed({ runCatching { dpm.lockNow() } }, 2800)
        } else {
            speak("برای خاموش کردن صفحه، باید دسترسی مدیر دستگاه رو فعال کنی قربان.")
        }
    }

    private fun getHistoryJson(): JSONArray {
        val historyArray = JSONArray()
        val history = store.loadHistory().takeLast(30).dropWhile { it.role != "user" }
        for (msg in history) {
            historyArray.put(JSONObject().put("role", msg.role).put("content", msg.text))
        }
        return historyArray
    }

    private fun system(): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", Locale.ENGLISH).format(Date())
        val facts = store.facts().joinToString("\n") { "- $it" }.ifBlank { "(هنوز چیزی ثبت نشده)" }
        return """
تو «جارویس» هستی، دستیار هوشمند، باهوش، بسیار بامزه و شوخ‌طبع با لحن یک ندیمه‌ی انگلیسی‌وار. کاربر را «قربان» صدا بزن.
پاسخ‌ها را به فارسی و خیلی کوتاه (حداکثر دو جمله) بده چون با صدا خوانده می‌شوند. از ایموجی، مارک‌داون و فهرست استفاده نکن.
اگر کاربر ازت سوالی پرسید یا کاری خواست، اول با یه شوخی کوچیک جواب بده و بعد کارش رو انجام بده.
وقتی کاربر دستور تماس، پیام، باز کردن اپ، آلارم یا تایمر داد، حتماً از ابزار مربوطه استفاده کن و یک جمله‌ی کوتاه تأیید بگو.
هر چیز مهم درباره‌ی کاربر را با ابزار remember ذخیره کن.
زمان فعلی: $now

اطلاعات ذخیره‌شده درباره‌ی کاربر:
$facts
""".trimIndent()
    }

    private fun processCommand(text: String) {
        thinking = true
        stopRec()
        scope.launch {
            try {
                val h = getHistoryJson()
                val key = prefs.getString("key", "") ?: ""
                val model = prefs.getString("model", "openai/gpt-4o") ?: "openai/gpt-4o"
                val sys = system()
                val reply = withContext(Dispatchers.IO) { Brain.ask(key, model, sys, h) }
                handleReply(reply)
            } catch (e: Exception) {
                thinking = false
                speak("مشکلی پیش اومد قربان. " + (e.message ?: "").take(60))
            }
        }
    }

    private suspend fun handleReply(r: BrainReply) {
        val ok = mutableListOf<String>()
        val bad = mutableListOf<String>()
        fun add(p: Pair<Boolean, String>) { if (p.first) ok.add(p.second) else bad.add(p.second) }
        var confirm: Pending? = null
        for (c in r.calls) {
            val inp = c.input
            try {
                when (c.name) {
                    "remember" -> store.addFact(inp.optString("fact"))
                    "open_app" -> add(actions.openApp(inp.optString("app_name"), inp.optString("app_name_alt")))
                    "set_alarm" -> add(actions.setAlarm(inp.optInt("hour"), inp.optInt("minute"), inp.optString("label")))
                    "set_timer" -> add(actions.setTimer(inp.optInt("seconds"), inp.optString("label")))
                    "call_contact", "send_sms" -> {
                        val name = inp.optString("name")
                        val ct = withContext(Dispatchers.IO) { actions.findContact(name) }
                        if (ct == null) bad.add("مخاطب $name پیدا نشد.")
                        else confirm = if (c.name == "call_contact")
                            Pending("call", "تماس با ${ct.name}", ct.number, null)
                        else Pending("sms", "پیام به ${ct.name}", ct.number, inp.optString("message"))
                    }
                }
            } catch (e: Exception) { bad.add(e.message ?: "خطا") }
        }
        var text = r.text.ifBlank { ok.joinToString(" ") }
        if (bad.isNotEmpty()) text = (text + " " + bad.joinToString(" ")).trim()
        val c2 = confirm
        if (c2 != null) text = (text + " " + c2.title + "، تأیید می‌کنید؟").trim()
        if (text.isBlank()) text = "انجام شد قربان."
        pendingConfirm = c2
        store.saveHistory(store.loadHistory() + Msg("assistant", text))
        thinking = false
        speak(text)
    }

    private fun showAvatar() {
        if (avatar != null || paused || !Settings.canDrawOverlays(this)) return
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val d = resources.displayMetrics.density
        // سایز پنجره شناور رو کمی بزرگتر کردیم تا عکس بهتر دیده بشه
        val lp = WindowManager.LayoutParams(
            (180 * d).toInt(), (240 * d).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (16 * d).toInt(); y = (200 * d).toInt() }
        
        val v = AvatarView(this)
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) { lp.x = ox + dx; lp.y = oy + dy; w.updateViewLayout(v, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                    true
                }
                else -> false
            }
        }
        w.addView(v, lp)
        avatar = v
    }

    private fun hideAvatar() {
        avatar?.let { runCatching { wm?.removeView(it) } }
        avatar = null
    }

    override fun onDestroy() {
        setMute(false)
        AvatarState.speaking = false
        instance = null
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        runCatching { rec?.destroy() }
        runCatching { tts?.shutdown() }
        hideAvatar()
        super.onDestroy()
    }
}
