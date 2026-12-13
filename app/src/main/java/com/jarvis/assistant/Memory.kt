package com.jarvis.assistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class Memory(ctx: Context) {
    private val prefs: SharedPreferences = ctx.getSharedPreferences("jarvis_memory", Context.MODE_PRIVATE)

    fun saveHistory(msgs: List<Msg>) {
        val arr = JSONArray()
        for (m in msgs) {
            arr.put(JSONObject().put("role", m.role).put("text", m.text))
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun loadHistory(): List<Msg> {
        val str = prefs.getString("history", "[]") ?: "[]"
        val list = mutableListOf<Msg>()
        try {
            val arr = JSONArray(str)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Msg(o.getString("role"), o.getString("text")))
            }
        } catch (_: Exception) {}
        return list
    }

    fun addFact(fact: String) {
        if (fact.isBlank()) return
        val facts = facts().toMutableList()
        facts.add(fact)
        prefs.edit().putString("facts", facts.joinToString("\n")).apply()
    }

    fun facts(): List<String> {
        val str = prefs.getString("facts", "") ?: ""
        if (str.isBlank()) return emptyList()
        return str.split("\n").filter { it.isNotBlank() }
    }

    // ذخیره چهره به همراه اسم
    fun saveFace(name: String, base64Image: String) {
        val facesStr = prefs.getString("faces", "{}") ?: "{}"
        try {
            val facesObj = JSONObject(facesStr)
            facesObj.put(name, base64Image)
            prefs.edit().putString("faces", facesObj.toString()).apply()
        } catch (e: Exception) {}
    }

    // دریافت لیست چهره‌های ذخیره شده
    fun getFaces(): Map<String, String> {
        val facesStr = prefs.getString("faces", "{}") ?: "{}"
        val map = mutableMapOf<String, String>()
        try {
            val facesObj = JSONObject(facesStr)
            val keys = facesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = facesObj.getString(k)
            }
        } catch (e: Exception) {}
        return map
    }

    fun addNote(note: String) {
        if (note.isBlank()) return
        val current = notes().toMutableList()
        current.add(note.trim())
        prefs.edit().putString("notes", current.takeLast(200).joinToString("\n")).apply()
    }

    fun notes(): List<String> {
        val value = prefs.getString("notes", "") ?: ""
        return value.split("\n").filter { it.isNotBlank() }
    }

    fun offlineContext(): String {
        val savedFacts = facts().takeLast(20)
        val savedNotes = notes().takeLast(8)
        return buildString {
            if (savedFacts.isNotEmpty()) {
                append("اطلاعاتی که کاربر خواسته به خاطر بسپارم: ")
                append(savedFacts.joinToString("؛ "))
                append("\\n")
            }
            if (savedNotes.isNotEmpty()) {
                append("یادداشت‌های اخیر کاربر: ")
                append(savedNotes.joinToString("؛ "))
            }
        }.trim()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
