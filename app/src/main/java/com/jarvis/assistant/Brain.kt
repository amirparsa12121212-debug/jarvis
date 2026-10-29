package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ToolCall(val name: String, val input: JSONObject)
data class BrainReply(val text: String, val calls: List<ToolCall>)

object Brain {
    private fun s(d: String) = JSONObject().put("type", "STRING").put("description", d)
    private fun n(d: String) = JSONObject().put("type", "INTEGER").put("description", d)
    private fun fn(name: String, desc: String, props: JSONObject, req: List<String>) =
        JSONObject().put("name", name).put("description", desc).put(
            "parameters",
            JSONObject().put("type", "OBJECT").put("properties", props).put("required", JSONArray(req))
        )

    private fun tools() = JSONArray().put(
        JSONObject().put("functionDeclarations", JSONArray()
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
        )
    )

    fun ask(apiKey: String, model: String, system: String, history: List<Msg>): BrainReply {
        if (apiKey.isBlank()) throw Exception("کلید API وارد نشده. از تنظیمات وارد کن.")
        val m = if (model.trim().startsWith("gemini")) model.trim() else "gemini-flash-latest"

        // ادغام پیام‌های پشت‌سرهم با نقش یکسان
        val merged = mutableListOf<Pair<String, String>>()
        for (h in history) {
            val role = if (h.role == "assistant") "model" else "user"
            if (merged.isNotEmpty() && merged.last().first == role)
                merged[merged.size - 1] = role to (merged.last().second + "\n" + h.text)
            else merged += role to h.text
        }
        val contents = JSONArray()
        merged.forEach { (role, text) ->
            contents.put(JSONObject().put("role", role)
                .put("parts", JSONArray().put(JSONObject().put("text", text))))
        }

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("tools", tools())

        val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream))
            .bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val msg = runCatching { JSONObject(resp).getJSONObject("error").getString("message") }.getOrDefault(resp.take(200))
            throw Exception("API $code: $msg")
        }

        val cands = JSONObject(resp).optJSONArray("candidates")
        if (cands == null || cands.length() == 0) throw Exception("پاسخی از مدل نیامد، دوباره امتحان کن.")
        val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            if (p.has("text")) text.append(p.getString("text"))
            val fc = p.optJSONObject("functionCall")
            if (fc != null) calls += ToolCall(fc.getString("name"), fc.optJSONObject("args") ?: JSONObject())
        }
        return BrainReply(text.toString().trim(), calls)
    }
}
