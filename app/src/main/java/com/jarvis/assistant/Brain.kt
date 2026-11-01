package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ToolCall(val name: String, val input: JSONObject)
data class BrainReply(val text: String, val calls: List<ToolCall>)

object Brain {
    private fun s(d: String) = JSONObject().put("type", "string").put("description", d)
    private fun n(d: String) = JSONObject().put("type", "number").put("description", d)

    private fun tool(name: String, desc: String, props: JSONObject, req: List<String> = emptyList()) =
        JSONObject().put("type", "function")
            .put("function", JSONObject().put("name", name).put("description", desc)
                .put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))))

    private fun tools() = JSONArray()
        .put(tool("call_contact", "تماس با مخاطب", JSONObject().put("name", s("نام مخاطب")), listOf("name")))
        .put(tool("send_sms", "ارسال پیامک", JSONObject().put("name", s("نام مخاطب")).put("text", s("متن پیام")), listOf("name", "text")))
        .put(tool("open_app", "باز کردن اپلیکیشن", JSONObject().put("app_name", s("نام اپ")), listOf("app_name")))
        .put(tool("set_alarm", "تنظیم ساعت", JSONObject().put("hour", n("ساعت")).put("minute", n("دقیقه")), listOf("hour", "minute")))
        .put(tool("set_timer", "تایمر معکوس", JSONObject().put("seconds", n("ثانیه")), listOf("seconds")))
        .put(tool("toggle_wifi", "روشن یا خاموش کردن وای‌فای", JSONObject().put("enable", JSONObject().put("type", "boolean").put("description", "true برای روشن، false برای خاموش")), listOf("enable")))
        .put(tool("toggle_bluetooth", "روشن یا خاموش کردن بلوتوث", JSONObject().put("enable", JSONObject().put("type", "boolean").put("description", "true برای روشن، false برای خاموش")), listOf("enable")))
        .put(tool("set_brightness", "تغییر روشنایی صفحه", JSONObject().put("level", n("میزان روشنایی بین 0 تا 255")), listOf("level")))
        .put(tool("remember", "ذخیره اطلاعات مهم کاربر", JSONObject().put("fact", s("جمله کوتاه")), listOf("fact")))
        // ابزارهای جدید
        .put(tool("add_calendar_event", "ثبت رویداد در تقویم", JSONObject().put("title", s("عنوان رویداد")).put("hour", n("ساعت")).put("minute", n("دقیقه")), listOf("title", "hour", "minute")))
        .put(tool("play_music", "پخش موسیقی", JSONObject()))

    fun ask(apiKey: String, model: String, system: String, history: JSONArray, imageBase64: String? = null): BrainReply {
        if (apiKey.isBlank()) throw Exception("کلید API وارد نشده است.")
        
        val url = URL("https://openrouter.ai/api/v1/chat/completions")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 30000
        conn.readTimeout = 30000
        conn.doOutput = true
        
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        
        val body = JSONObject().put("model", model)
        
        if (imageBase64 != null) {
            val messagesArray = JSONArray()
            messagesArray.put(JSONObject().put("role", "system").put("content", system))
            
            val userMessage = JSONObject().put("role", "user")
            val contentArray = JSONArray()
            contentArray.put(JSONObject().put("type", "text").put("text", "این عکس رو تحلیل کن، متن‌هاش رو بخون یا اشیاش رو تشخیص بده و به فارسی جواب بده."))
            contentArray.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64")))
            userMessage.put("content", contentArray)
            messagesArray.put(userMessage)
            body.put("messages", messagesArray)
        } else {
            body.put("messages", history)
            body.put("tools", tools())
            body.put("tool_choice", "auto")
        }

        val outputStream = conn.outputStream
        outputStream.write(body.toString().toByteArray(Charsets.UTF_8))
        outputStream.flush()
        outputStream.close()

        val responseCode = conn.responseCode
        if (responseCode != 200) {
            val errorStream = conn.errorStream?.bufferedReader()?.use { it.readText() }
            throw Exception("خطای سرور ($responseCode): $errorStream")
        }

        val response = conn.inputStream.bufferedReader().use { it.readText() }
        val jsonResponse = JSONObject(response)
        val message = jsonResponse.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        
        val replyText = message.optString("content", "")
        val calls = mutableListOf<ToolCall>()
        
        if (message.has("tool_calls")) {
            val toolCallsArray = message.getJSONArray("tool_calls")
            for (i in 0 until toolCallsArray.length()) {
                val call = toolCallsArray.getJSONObject(i)
                val function = call.getJSONObject("function")
                calls.add(ToolCall(function.getString("name"), JSONObject(function.getString("arguments"))))
            }
        }
        
        return BrainReply(replyText, calls)
    }
}
