package com.piwza.applejuice

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val number: String, val label: String, val enabled: Boolean)
data class Hist(val number: String, val time: Long, val status: String, val durationSec: Int, val sim: Int)

/** Local-only storage (SharedPreferences + JSON). Nothing leaves the device. */
object Store {
    private lateinit var p: SharedPreferences

    fun init(c: Context) {
        if (!::p.isInitialized) p = c.applicationContext.getSharedPreferences("applejuice", Context.MODE_PRIVATE)
    }

    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    var delaySec: Int
        get() = p.getInt("delay", 1)
        set(v) = p.edit().putInt("delay", v.coerceIn(0, 30)).apply()

    var speaker: Boolean
        get() = p.getBoolean("speaker", true)
        set(v) = p.edit().putBoolean("speaker", v).apply()

    fun whitelist(): List<Entry> {
        val arr = JSONArray(p.getString("whitelist", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Entry(o.getString("n"), o.optString("l"), o.optBoolean("e", true))
        }
    }

    fun saveWhitelist(list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.number).put("l", it.label).put("e", it.enabled)) }
        p.edit().putString("whitelist", arr.toString()).apply()
    }

    fun history(): List<Hist> {
        val arr = JSONArray(p.getString("history", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Hist(o.getString("n"), o.getLong("t"), o.getString("s"), o.optInt("d"), o.optInt("sim", 1))
        }.reversed()
    }

    fun addHistory(h: Hist) {
        val arr = JSONArray(p.getString("history", "[]"))
        arr.put(JSONObject().put("n", h.number).put("t", h.time).put("s", h.status).put("d", h.durationSec).put("sim", h.sim))
        // keep latest 500
        val trimmed = JSONArray()
        for (i in maxOf(0, arr.length() - 500) until arr.length()) trimmed.put(arr.get(i))
        p.edit().putString("history", trimmed.toString()).apply()
    }

    fun clearHistory() = p.edit().putString("history", "[]").apply()
}
