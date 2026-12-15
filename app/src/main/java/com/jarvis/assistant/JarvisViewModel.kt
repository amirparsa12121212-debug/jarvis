package com.jarvis.assistant

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Msg(val role: String, val text: String)
enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }
data class Pending(val kind: String, val title: String, val number: String, val body: String?)

class JarvisViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Memory(app)
    private val actions = Actions(app)
    private val prefs = app.getSharedPreferences("jarvis_prefs", 0)

    var apiKey by mutableStateOf(prefs.getString("key", "") ?: "")
    var model by mutableStateOf(prefs.getString("model", "openai/gpt-4o") ?: "openai/gpt-4o")
    var lang by mutableStateOf(prefs.getString("lang", "fa-IR") ?: "fa-IR")
    var voiceOn by mutableStateOf(prefs.getBoolean("voice", true))
    var voskStatus by mutableStateOf(if (VoskModelStore.isInstalled(app)) "مدل فارسی Vosk نصب است." else "مدل فارسی Vosk هنوز وارد نشده است.")
        private set

    val messages = MutableStateFlow(store.loadHistory())
    val mode = MutableStateFlow(Mode.IDLE)
    val micActive = MutableStateFlow(false)
    val error = MutableStateFlow("")
    val pending = MutableStateFlow<Pending?>(null)
    val isFullScreen = MutableStateFlow(false)
    private val localCommands = LocalCommandRouter(app)
    var offlineBrain by mutableStateOf(LocalBrain.snapshot())
        private set

    init { LocalBrain.prepare(app) { offlineBrain = it } }

    fun importVoskModel(uri: Uri) {
        viewModelScope.launch {
            voskStatus = "در حال وارد کردن مدل فارسی؛ لطفاً برنامه را نبند..."
            try {
                withContext(Dispatchers.IO) { VoskModelStore.importFolder(getApplication(), uri) }
                voskStatus = "مدل فارسی Vosk با موفقیت نصب شد."
                error.value = ""
            } catch (e: Exception) {
                voskStatus = "وارد کردن مدل ناموفق بود."
                error.value = e.message ?: "خطای ناشناخته هنگام وارد کردن مدل."
            }
        }
    }

    fun downloadOfflineBrain() { LocalBrain.downloadAndLoad(getApplication()) { offlineBrain = it } }
    private var manualMicSession = false
    var askFaceName by mutableStateOf(false)
    var currentFaceBase64 by mutableStateOf<String?>(null)

    private val voice = VoiceIO(
        app, lang,
        cbText = { spoken -> micActive.value = false; send(spoken) },
        cbError = {
            micActive.value = false
            mode.value = Mode.IDLE
            error.value = it
            releaseManualMic()
        },
        cbListening = { active -> micActive.value = active }
    )

    fun saveSettings(key: String, m: String, l: String, v: Boolean) {
        apiKey = key.trim(); model = m.trim(); lang = l.trim(); voiceOn = v
        voice.lang = lang
        prefs.edit().putString("key", apiKey).putString("model", model)
            .putString("lang", lang).putBoolean("voice", voiceOn).apply()
    }

    fun clearMemory() { store.clear(); messages.value = emptyList() }
    private fun addMsg(m: Msg) { messages.value = messages.value + m; store.saveHistory(messages.value) }

    private fun system(): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", Locale.ENGLISH).format(Date())
        val facts = store.facts().joinToString("\n") { "- $it" }.ifBlank { "(هنوز چیزی ثبت نشده)" }
        return """
تو «جارویس» هستی، دستیار هوشمند، باهوش، بسیار بامزه و شوخ‌طبع با لحن یک ندیمه‌ی انگلیسی‌وار. کاربر را «قربان» صدا بزن.
پاسخ‌ها را به فارسی و کوتاه (حداکثر دو سه جمله) بده چون با صدا خوانده می‌شوند.
اگر کاربر ازت سوالی پرسید یا کاری خواست، اول با یه شوخی کوچیک جواب بده و بعد کارش رو انجام بده.
هر چیز مهم درباره‌ی کاربر را با ابزار remember ذخیره کن.
زمان فعلی: $now

اطلاعات ذخیره‌شده درباره‌ی کاربر:
$facts
""".trimIndent()
    }

    private fun buildHistory(): org.json.JSONArray {
        val historyArray = org.json.JSONArray()
        val recentMessages = messages.value.takeLast(12).dropWhile { it.role != "user" }
        for (msg in recentMessages) historyArray.put(org.json.JSONObject().put("role", msg.role).put("content", msg.text))
        return historyArray
    }

    fun setFullScreen(enabled: Boolean) { isFullScreen.value = enabled }
    private fun hasNetwork(): Boolean {
        val cm = getApplication<Application>().getSystemService(Application.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        return cm.activeNetworkInfo?.isConnected == true
    }

    fun send(text: String) {
        if (text.isBlank()) { releaseManualMic(); return }
        error.value = ""
        val cleanText = text.trim()
        addMsg(Msg("user", cleanText))
        val localResult = runCatching { localCommands.execute(cleanText) }.getOrNull()
        if (localResult != null) {
            when (localResult.action) {
                LocalCommandAction.SHOW_AVATAR -> WakeService.instance?.showAvatarFromUi()
                LocalCommandAction.HIDE_AVATAR -> WakeService.instance?.hideAvatarFromUi()
                LocalCommandAction.FULL_SCREEN -> setFullScreen(true)
                LocalCommandAction.EXIT_FULL_SCREEN -> setFullScreen(false)
                LocalCommandAction.NONE -> Unit
            }
            say(localResult.response); return
        }
        val knownAnswer = OfflineKnowledge.answer(cleanText)
        if (knownAnswer != null) { say(knownAnswer); return }
        mode.value = Mode.THINKING
        LocalBrain.send(cleanText, store.offlineContext()) { answer, localError ->
            if (!answer.isNullOrBlank()) say(answer)
            else {
                val message = localError ?: "مغز آفلاین هنوز آماده نیست."
                error.value = message
                say(message)
            }
        }
    }

    fun sendImage(base64Image: String) {
        mode.value = Mode.IDLE
        say("تحلیل تصویر در حالت کاملاً آفلاین هنوز فعال نیست؛ برای حفظ حریم خصوصی، تصویر را به اینترنت نمی‌فرستم.")
    }
    fun saveFace(name: String) {
        currentFaceBase64?.let { base64 ->
            store.saveFace(name, base64)
            addMsg(Msg("assistant", "باشه قربان، چهره‌ی $name رو به خاطر سپردم."))
        }
        askFaceName = false; currentFaceBase64 = null
    }
    fun cancelSaveFace() { askFaceName = false; currentFaceBase64 = null }

    private suspend fun handle(r: BrainReply) {
        val ok = mutableListOf<String>()
        val bad = mutableListOf<String>()
        var confirm: Pending? = null
        for (c in r.calls) {
            val inp = c.input
            try {
                when (c.name) {
                    "remember" -> store.addFact(inp.optString("fact"))
                    "add_calendar_event" -> actions.addCalendarEvent(inp.optString("title"), inp.optInt("hour"), inp.optInt("minute")).let { if (it.first) ok += it.second else bad += it.second }
                    "open_app" -> actions.openApp(inp.optString("app_name"), inp.optString("app_name_alt")).let { if (it.first) ok += it.second else bad += it.second }
                    "set_alarm" -> actions.setAlarm(inp.optInt("hour"), inp.optInt("minute"), inp.optString("label")).let { if (it.first) ok += it.second else bad += it.second }
                    "set_timer" -> actions.setTimer(inp.optInt("seconds"), inp.optString("label")).let { if (it.first) ok += it.second else bad += it.second }
                    "toggle_wifi" -> actions.toggleWifi(inp.optBoolean("enable")).let { if (it.first) ok += it.second else bad += it.second }
                    "toggle_bluetooth" -> actions.toggleBluetooth(inp.optBoolean("enable")).let { if (it.first) ok += it.second else bad += it.second }
                    "set_brightness" -> actions.setBrightness(inp.optInt("level")).let { if (it.first) ok += it.second else bad += it.second }
                    "call_contact", "send_sms" -> {
                        val name = inp.optString("name")
                        val ct = withContext(Dispatchers.IO) { actions.findContact(name) }
                        if (ct == null) bad += "مخاطب «$name» پیدا نشد."
                        else confirm = if (c.name == "call_contact") Pending("call", "تماس با ${ct.name}", ct.number, null)
                        else Pending("sms", "پیام به ${ct.name}", ct.number, inp.optString("message"))
                    }
                }
            } catch (e: Exception) { bad += e.message ?: "خطا" }
        }
        var text = r.text.ifBlank { ok.joinToString(" ") }
        if (confirm != null && text.isBlank()) text = "تأیید می‌کنید قربان؟"
        if (bad.isNotEmpty()) text = (text + " " + bad.joinToString(" ")).trim()
        if (text.isBlank()) text = "انجام شد."
        pending.value = confirm; say(text)
    }

    private fun say(text: String) {
        addMsg(Msg("assistant", text))
        if (voiceOn) {
            mode.value = Mode.SPEAKING
            voice.speak(text) {
                if (mode.value == Mode.SPEAKING) mode.value = Mode.IDLE
                releaseManualMic()
            }
        } else { mode.value = Mode.IDLE; releaseManualMic() }
    }
    private fun releaseManualMic() {
        if (!manualMicSession) return
        manualMicSession = false; micActive.value = false
        WakeService.instance?.resume()
    }
    fun showMicPermissionError() {
        error.value = "برای استفاده از فرمان صوتی، مجوز میکروفون را در تنظیمات برنامه فعال کن."
        mode.value = Mode.IDLE
    }
    fun confirmPending() {
        val p = pending.value ?: return
        pending.value = null
        val res = try { if (p.kind == "call") actions.call(p.number) else actions.sms(p.number, p.body ?: "") }
        catch (e: Exception) { false to (e.message ?: "خطا") }
        if (!res.first || p.kind == "sms") say(res.second) else mode.value = Mode.IDLE
    }
    fun cancelPending() { pending.value = null; say("لغو شد.") }
    fun startListening() {
        val granted = getApplication<Application>().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) { AppControl.requestMic?.invoke() ?: showMicPermissionError(); return }
        if (!VoskModelStore.isInstalled(getApplication())) {
            error.value = "ابتدا در تنظیمات، پوشه مدل فارسی Vosk را وارد کن."
            return
        }
        error.value = ""
        manualMicSession = true
        WakeService.instance?.pause()
        mode.value = Mode.LISTENING
        voice.listen()
    }
    fun toggleListening() {
        when (mode.value) {
            Mode.LISTENING -> { voice.stopListening(); mode.value = Mode.IDLE; releaseManualMic() }
            Mode.SPEAKING -> { voice.stopSpeaking(); mode.value = Mode.IDLE; releaseManualMic() }
            Mode.THINKING -> Unit
            Mode.IDLE -> startListening()
        }
    }
    override fun onCleared() { voice.destroy(); releaseManualMic() }
}
