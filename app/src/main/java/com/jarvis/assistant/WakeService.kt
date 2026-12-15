package com.jarvis.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.Manifest
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.*
import android.provider.Settings
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

class WakeService : Service() {
    companion object {
        @Volatile var instance: WakeService? = null
        const val ACTION_STOP = "com.jarvis.assistant.STOP"
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: SharedPreferences
    private lateinit var store: Memory
    private lateinit var actions: Actions
    private lateinit var localCommands: LocalCommandRouter
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsOk = false
    private var speaking = false
    private var thinking = false
    private var paused = false
    private var offlineSpeechUnavailable = false
    private var conversationActive = false
    private var pendingConfirm: Pending? = null
    private val conversationEnd = object : Runnable {
        override fun run() {
            if (speaking || thinking) {
                main.postDelayed(this, 5000)
            } else {
                conversationActive = false
                avatarWanted = false
                hideAvatar()
            }
        }
    }
    private var avatar: AvatarView? = null
    private var avatarWanted = false
    private var wm: WindowManager? = null
    private val restart = Runnable { startRec() }
    private val speakGuard = Runnable {
        if (speaking) { speaking = false; AvatarState.speaking = false; afterSpeech() }
    }
    
    private val batteryCheck = object : Runnable {
        override fun run() {
            checkBattery()
            main.postDelayed(this, 15 * 60 * 1000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = getSharedPreferences("jarvis_prefs", MODE_PRIVATE)
        store = Memory(this)
        actions = Actions(this)
        localCommands = LocalCommandRouter(this, store, actions)

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("jarvis_wake", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "jarvis_wake")
            .setContentTitle("جارویس در حال گوش دادن است")
            .setContentText("هر دستوری داری بگو...")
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
                restartSoon(300)
            }
        }
        
        main.postDelayed(batteryCheck, 5000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    fun pause() { paused = true; stopRec(); setMute(false); hideAvatar() }

    fun showAvatarFromUi() {
        avatarWanted = true
        showAvatar()
    }

    fun hideAvatarFromUi() {
        avatarWanted = false
        hideAvatar()
    }

    fun resume() {
        paused = false
        if (avatarWanted) showAvatar()
        if (!speaking && !thinking) restartSoon(300)
    }

    // Never mute the device's global media/notification streams.
    // Speech recognition and TTS are coordinated by stopping/restarting the recognizer.
    private fun setMute(on: Boolean) = Unit

    private fun setupVoice() {
        val t = tts ?: return
        val loc = Locale.forLanguageTag(prefs.getString("lang", "fa-IR") ?: "fa-IR")
        val offlineVoice = t.voices?.firstOrNull {
            it.locale.language == loc.language && !it.isNetworkConnectionRequired
        }
        if (offlineVoice == null) {
            ttsOk = false
            return
        }
        t.voice = offlineVoice
        val r = t.setLanguage(loc)
        ttsOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        
        t.setPitch(1.0f)
        t.setSpeechRate(0.94f)
        
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { AvatarState.speaking = true; avatar?.invalidate() }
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
            avatar?.invalidate()
            val utteranceId = "jarvis-${System.currentTimeMillis()}"
            val res = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (res != TextToSpeech.SUCCESS) { speaking = false; AvatarState.speaking = false; afterSpeech() }
        }, 100)
    }

    private fun spoken(id: String?) {
        main.removeCallbacks(speakGuard)
        speaking = false
        AvatarState.speaking = false
        avatar?.invalidate()
        afterSpeech()
    }

    private fun afterSpeech() {
        if (!avatarWanted) hideAvatar()
        restartSoon(200)
    }

    private fun restartSoon(ms: Long = 500) { main.removeCallbacks(restart); main.postDelayed(restart, ms) }

    private fun stopRec() {
        main.removeCallbacks(restart)
        val r = rec
        rec = null
        main.post { runCatching { r?.destroy() } }
    }

    private fun startRec() {
        if (paused || speaking || thinking || offlineSpeechUnavailable) return
        if (VoskModelStore.isInstalled(this)) {
            offlineSpeechUnavailable = true
            updateStatusNotification("مدل فارسی Vosk آماده است؛ برای صحبت، دکمه میکروفون داخل برنامه را لمس کن")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateStatusNotification("مجوز میکروفون فعال نیست")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            offlineSpeechUnavailable = true
            updateStatusNotification("تشخیص گفتار آفلاین فارسی روی این گوشی در دسترس نیست")
            return
        }
        try {
            runCatching { rec?.destroy() }
            setMute(true)
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            rec = r
            r.setRecognitionListener(listener)
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.getString("lang", "fa-IR") ?: "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            r.startListening(i)
        } catch (e: UnsupportedOperationException) {
            offlineSpeechUnavailable = true
            updateStatusNotification("تشخیص گفتار آفلاین روی این گوشی پشتیبانی نمی‌شود")
        } catch (e: Exception) {
            stopRec()
            updateStatusNotification("راه‌اندازی میکروفون ناموفق بود؛ تلاش دوباره انجام می‌شود")
            restartSoon(1500)
        }
    }

    private fun updateStatusNotification(message: String) {
        val notification = Notification.Builder(this, "jarvis_wake")
            .setContentTitle("جارویس")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        getSystemService(NotificationManager::class.java).notify(2, notification)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {
            updateStatusNotification("میکروفون فعال است؛ برای شروع بگو جارویس")
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
        override fun onError(e: Int) {
            if (e == 9) { stopSelf(); return }
            if (e == 12 || e == 13) {
                offlineSpeechUnavailable = true
                stopRec()
                updateStatusNotification("مدل تشخیص گفتار آفلاین برای زبان فارسی نصب یا پشتیبانی نمی‌شود")
                return
            }
            restartSoon(if (e == 8) 1000 else 700)
        }
        override fun onResults(b: Bundle?) {
            val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
            if (list.isEmpty()) { restartSoon(); return }
            handleHeard(list)
        }
    }

    private fun handleHeard(list: List<String>) {
        val text = list.firstOrNull()?.trim() ?: return
        if (speaking) return

        val normalized = text.replace('ي', 'ی').replace('ك', 'ک').trim()
        val wakeWord = normalized == "جارویس" || normalized.startsWith("جارویس ") ||
            normalized.startsWith("جارویس،") || normalized == "هی جارویس" ||
            normalized.startsWith("هی جارویس ")
        if (!conversationActive && !wakeWord) {
            restartSoon(200)
            return
        }

        conversationActive = true
        avatarWanted = true
        showAvatar()
        main.removeCallbacks(conversationEnd)
        main.postDelayed(conversationEnd, 18000)

        val p = pendingConfirm
        if (p != null) {
            answerConfirm(p, list)
            return
        }
        processCommand(text)
    }

    private fun answerConfirm(p: Pending, all: List<String>) {
        pendingConfirm = null
        val yesWords = listOf("بله", "آره", "اره", "تایید", "تأیید", "باشه", "انجامبده", "اوکی", "ok", "yes")
        val yes = all.any { s -> yesWords.any { s.contains(it) } }
        if (!yes) { speak("لغو شد."); return }
        val res = try {
            if (p.kind == "call") actions.call(p.number) else actions.sms(p.number, p.body ?: "")
        } catch (e: Exception) { false to (e.message ?: "خطا") }
        if (p.kind == "call" && res.first) { avatarWanted = false }
        speak(res.second)
    }

    private fun checkBattery() {
        if (speaking || thinking) return
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale.toFloat()).toInt() else 100

        if (batteryPct <= 20) {
            speak("قربان، باتری گوشی به $batteryPct درصد رسیده. لطفاً شارژر را وصل کنید.")
        }
    }

    private fun tryOfflineCommand(text: String): Boolean {
        val t = text.lowercase()
        return when {
            t.contains("وای فای") || t.contains("وای‌فای") -> {
                val enable = !t.contains("خاموش")
                actions.toggleWifi(enable)
                speak(if (enable) "وای‌فای روشن شد." else "وای‌فای خاموش شد.")
                true
            }
            t.contains("بلوتوث") -> {
                val enable = !t.contains("خاموش")
                actions.toggleBluetooth(enable)
                speak(if (enable) "بلوتوث روشن شد." else "بلوتوث خاموش شد.")
                true
            }
            t.contains("روشنایی") -> {
                if (t.contains("زیاد") || t.contains("بیشتر")) { actions.setBrightness(255); speak("روشنایی زیاد شد."); true }
                else if (t.contains("کم") || t.contains("کمتر")) { actions.setBrightness(30); speak("روشنایی کم شد."); true }
                else { speak("چقدر روشنایی؟"); true }
            }
            t.contains("موسیقی") || t.contains("آهنگ") -> {
                actions.playMusic()
                true
            }
            else -> false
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
پاسخ‌ها را به فارسی و خیلی کوتاه (حداکثر دو جمله) بده چون با صدا خوانده می‌شوند.
اگر کاربر ازت سوالی پرسید یا کاری خواست، اول با یه شوخی کوچیک جواب بده و بعد کارش رو انجام بده.
هر چیز مهم درباره‌ی کاربر را با ابزار remember ذخیره کن.
زمان فعلی: $now
""".trimIndent()
    }

    private fun processCommand(text: String) {
        thinking = true
        stopRec()

        val local = runCatching { localCommands.execute(text) }.getOrNull()
        if (local != null) {
            when (local.action) {
                LocalCommandAction.SHOW_AVATAR -> { avatarWanted = true; showAvatar() }
                LocalCommandAction.HIDE_AVATAR -> { avatarWanted = false; hideAvatar() }
                LocalCommandAction.FULL_SCREEN -> { avatarWanted = true; showAvatar() }
                LocalCommandAction.EXIT_FULL_SCREEN -> { avatarWanted = true; showAvatar() }
                LocalCommandAction.NONE -> Unit
            }
            thinking = false
            speak(local.response)
            return
        }

        val knownAnswer = OfflineKnowledge.answer(text)
        if (knownAnswer != null) {
            thinking = false
            speak(knownAnswer)
            return
        }

        LocalBrain.send(text, store.offlineContext()) { answer, localError ->
            thinking = false
            speak(answer ?: localError ?: "مغز آفلاین هنوز آماده نیست. ابتدا مدل محلی را از تنظیمات آماده کن.")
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
                    "toggle_wifi" -> add(actions.toggleWifi(inp.optBoolean("enable")))
                    "toggle_bluetooth" -> add(actions.toggleBluetooth(inp.optBoolean("enable")))
                    "set_brightness" -> add(actions.setBrightness(inp.optInt("level")))
                    "add_calendar_event" -> add(actions.addCalendarEvent(inp.optString("title"), inp.optInt("hour"), inp.optInt("minute")))
                    "play_music" -> add(actions.playMusic())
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
