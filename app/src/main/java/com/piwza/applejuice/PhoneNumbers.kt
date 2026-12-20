package com.piwza.applejuice

object PhoneNumbers {

    /**
     * Turns any written form of a phone number into a key that can be compared:
     * digits only, without the Thai country code (66) and without the leading 0.
     * "081-234-5678", "+66 81 234 5678", "66812345678" and Thai digits all become "812345678".
     */
    fun normalize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val digits = StringBuilder()
        for (c in raw) {
            val d = Character.digit(c, 10)
            if (d >= 0) digits.append('0' + d)
        }
        var s = digits.toString()
        if (s.startsWith("00")) s = s.substring(2)
        if (s.startsWith("66") && s.length >= 10) s = s.substring(2)
        return s.trimStart('0')
    }

    /** Could this be a real phone number? Between 3 digits (short codes) and 15 (the world maximum). */
    fun isPlausible(raw: String?): Boolean = normalize(raw).length in 3..15

    /** True when both numbers are the same line, whatever format they were written in. */
    fun matches(a: String?, b: String?): Boolean {
        val x = normalize(a)
        if (x.length < 3) return false
        return x == normalize(b)
    }
}
