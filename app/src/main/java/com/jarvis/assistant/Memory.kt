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

    fun clear() {
        prefs.edit().clear().apply()
    }
}
