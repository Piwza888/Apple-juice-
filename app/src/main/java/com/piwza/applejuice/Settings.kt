package com.piwza.applejuice

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class AllowedNumber(val number: String, val name: String)

/**
 * Settings live in device-protected storage, so auto-answer also works
 * after the phone restarts, before it is unlocked for the first time.
 */
class Settings private constructor(private val prefs: SharedPreferences) {

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).commit()
        }

    var delaySec: Int
        get() = prefs.getInt(KEY_DELAY, DEFAULT_DELAY).coerceIn(MIN_DELAY, MAX_DELAY)
        set(value) {
            prefs.edit().putInt(KEY_DELAY, value.coerceIn(MIN_DELAY, MAX_DELAY)).commit()
        }

    fun numbers(): List<AllowedNumber> {
        val raw = prefs.getString(KEY_NUMBERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<AllowedNumber>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optString("n", "")
                if (n.isNotBlank()) out.add(AllowedNumber(n, o.optString("name", "")))
            }
            out
        } catch (e: Exception) {
            AJLog.w("Could not read saved numbers", e)
            emptyList()
        }
    }

    fun addNumber(number: String, name: String): AddResult {
        val clean = number.trim()
        if (!PhoneNumbers.isPlausible(clean)) return AddResult.INVALID
        val key = PhoneNumbers.normalize(clean)
        val list = numbers().toMutableList()
        if (list.any { PhoneNumbers.normalize(it.number) == key }) return AddResult.DUPLICATE
        list.add(AllowedNumber(clean, name.trim()))
        save(list)
        return AddResult.ADDED
    }

    fun removeNumber(number: String) {
        val key = PhoneNumbers.normalize(number)
        save(numbers().filterNot { PhoneNumbers.normalize(it.number) == key })
    }

    private fun save(list: List<AllowedNumber>) {
        val arr = JSONArray()
        for (item in list) arr.put(JSONObject().put("n", item.number).put("name", item.name))
        prefs.edit().putString(KEY_NUMBERS, arr.toString()).commit()
    }

    enum class AddResult { ADDED, DUPLICATE, INVALID }

    companion object {
        private const val PREFS_NAME = "settings"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_DELAY = "delay_sec"
        private const val KEY_NUMBERS = "numbers"
        const val DEFAULT_DELAY = 2
        const val MIN_DELAY = 0
        const val MAX_DELAY = 30

        fun get(context: Context): Settings {
            val storage = context.applicationContext.createDeviceProtectedStorageContext()
            return Settings(storage.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
        }
    }
}
