package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ToolCall(val name: String, val input: JSONObject)
data class BrainReply(val text: String, val calls: List<ToolCall>)

object Brain {
    private fun s(d: String) = JSONObject().put("type", "string").put("description", d)
    private fun n(d: String) = JSONObject().put("type", "integer").put("description", d)
    private fun fn(name: String, desc: String, props: JSONObject, req: List<String>) =
        JSONObject().put("type", "function").put(
            "function",
            JSONObject().put("name", name).put("description", desc).put(
                "parameters",
                JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))
            )
        )

    private fun tools() = JSONArray()
        .put(fn("call_contact", "تماس تلفنی با یکی از مخاطبین کاربر",
            JSONObject().put("name", s("نام مخاطب همان‌طور که کاربر گفت")), listOf("name")))
        .put(fn("send_sms", "ارسال پیامک به یکی از مخاطبین",
            JSONObject().put("name", s("نام مخاطب")).put("message", s("متن پیام")), listOf("name", "message")))
        .put(fn("open_app", "باز کردن یک اپلیکیشن روی گوشی",
            JSONObject().put("app_name", s("نام اپ به فارسی همان‌طور که کاربر گفت"))
                .put("app_name_alt", s("نام انگلیسی اپ، مثلا telegram یا camera")), listOf("app_name")))
        .put(fn("set_alarm", "تنظیم آلارم برای یک ساعت مشخص (فرمت ۲۴ ساعته)",
            JSONObject().put("hour", n("ساعت ۰ تا ۲۳")).put("minute", n("دقیقه ۰ تا ۵۹")).put("label", s("برچسب اختیاری")),
            listOf("hour", "minute")))
        .put(fn("set_timer", "تنظیم تایمر شمارش معکوس",
            JSONObject().put("seconds", n("مدت تایمر به ثانیه")).put("label", s("برچسب اختیاری")), listOf("seconds")))
        .put(fn("remember", "ذخیره یک واقعیت مهم درباره کاربر برای همیشه (اسم، علایق، ترجیحات)",
            JSONObject().put("fact", s("جمله کوتاه")), listOf("fact")))

    fun ask(apiKey: String, model: String, system: String, history: List<Msg>): BrainReply {
        if (apiKey.isBlank()) throw Exception("کلید API وارد نشده. از تنظیمات وارد کن.")
        // اگر اسم مدل از نوع OpenRouter نبود (بدون /)، روتر رایگان استفاده می‌شود
        val m = if (model.contains("/")) model.trim() else "openrouter/free"

        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        history.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.text)) }

        val body = JSONObject().put("model", m).put("max_tokens", 1024)
            .put("messages", msgs).put("tools", tools())

        val conn = (URL("https://openrouter.ai/api/v1/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 90000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer " + apiKey.trim())
            setRequestProperty("X-Title", "Jarvis")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream))
            .bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val msg = runCatching { JSONObject(resp).getJSONObject("error").getString("message") }.getOrDefault(resp.take(200))
            throw Exception("API $code: $msg")
        }

        val root = JSONObject(resp)
        val err = root.optJSONObject("error")
        if (err != null) throw Exception(err.optString("message", "خطای OpenRouter"))
        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) throw Exception("پاسخی از مدل نیامد، دوباره امتحان کن.")
        val msg = choices.getJSONObject(0).getJSONObject("message")
        val text = if (msg.isNull("content")) "" else msg.getString("content")
        val calls = mutableListOf<ToolCall>()
        val tc = msg.optJSONArray("tool_calls")
        if (tc != null) {
            for (i in 0 until tc.length()) {
                val f = tc.getJSONObject(i).getJSONObject("function")
                val args = runCatching { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) }
                    .getOrDefault(JSONObject())
                calls += ToolCall(f.getString("name"), args)
            }
        }
        return BrainReply(text.trim(), calls)
    }
}
