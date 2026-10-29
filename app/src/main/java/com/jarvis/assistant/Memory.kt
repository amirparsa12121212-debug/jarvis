package com.jarvis.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Memory(ctx: Context) {
    private val p = ctx.getSharedPreferences("jarvis_mem", Context.MODE_PRIVATE)

    fun loadHistory(): List<Msg> {
        val a = JSONArray(p.getString("hist", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Msg(o.getString("r"), o.getString("t"))
        }
    }

    fun saveHistory(l: List<Msg>) {
        val a = JSONArray()
        l.takeLast(80).forEach { a.put(JSONObject().put("r", it.role).put("t", it.text)) }
        p.edit().putString("hist", a.toString()).apply()
    }

    fun facts(): List<String> {
        val a = JSONArray(p.getString("facts", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun addFact(f: String) {
        if (f.isBlank()) return
        val a = JSONArray()
        (facts() + f.trim()).takeLast(100).forEach { a.put(it) }
        p.edit().putString("facts", a.toString()).apply()
    }

    fun clear() { p.edit().clear().apply() }
}
