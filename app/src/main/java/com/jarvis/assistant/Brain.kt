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
    private fun tool(name: String, desc: String, props: JSONObject, req: List<String>) =
        JSONObject().put("name", name).put("description", desc).put(
            "input_schema",
            JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))
        )

    private fun tools() = JSONArray()
        .put(tool("call_contact", "تماس تلفنی با یکی از مخاطبین کاربر",
            JSONObject().put("name", s("نام مخاطب همان‌طور که کاربر گفت")), listOf("name")))
        .put(tool("send_sms", "ارسال پیامک به یکی از مخاطبین",
            JSONObject().put("name", s("نام مخاطب")).put("message", s("متن پیام")), listOf("name", "message")))
        .put(tool("open_app", "باز کردن یک اپلیکیشن روی گوشی",
            JSONObject().put("app_name", s("نام اپ به فارسی همان‌طور که کاربر گفت"))
                .put("app_name_alt", s("نام انگلیسی اپ، مثلا telegram یا camera")), listOf("app_name")))
        .put(tool("set_alarm", "تنظیم آلارم برای یک ساعت مشخص (فرمت ۲۴ ساعته)",
            JSONObject().put("hour", n("ساعت ۰ تا ۲۳")).put("minute", n("دقیقه ۰ تا ۵۹")).put("label", s("برچسب اختیاری")),
            listOf("hour", "minute")))
        .put(tool("set_timer", "تنظیم تایمر شمارش معکوس",
            JSONObject().put("seconds", n("مدت تایمر به ثانیه")).put("label", s("برچسب اختیاری")), listOf("seconds")))
        .put(tool("remember", "ذخیره یک واقعیت مهم درباره کاربر برای همیشه (اسم، علایق، ترجیحات)",
            JSONObject().put("fact", s("جمله کوتاه")), listOf("fact")))

    fun ask(apiKey: String, model: String, system: String, history: List<Msg>): BrainReply {
        if (apiKey.isBlank()) throw Exception("کلید API وارد نشده. از تنظیمات وارد کن.")
        val msgs = JSONArray()
        history.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.text)) }
        val body = JSONObject().put("model", model).put("max_tokens", 1024)
            .put("system", system).put("tools", tools()).put("messages", msgs)
        val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000; doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-api-key", apiKey.trim())
            setRequestProperty("anthropic-version", "2023-06-01")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream))
            .bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val m = runCatching { JSONObject(resp).getJSONObject("error").getString("message") }.getOrDefault(resp.take(200))
            throw Exception("API $code: $m")
        }
        val content = JSONObject(resp).getJSONArray("content")
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        for (i in 0 until content.length()) {
            val b = content.getJSONObject(i)
            when (b.getString("type")) {
                "text" -> text.append(b.getString("text"))
                "tool_use" -> calls += ToolCall(b.getString("name"), b.getJSONObject("input"))
            }
        }
        return BrainReply(text.toString().trim(), calls)
    }
}
