package com.piwza.applejuice

object PhoneUtil {
    /** Normalise to digits; +66812345678 and 0812345678 both become 0812345678. */
    fun normalize(raw: String): String {
        var d = raw.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.removePrefix("00")
        if (d.startsWith("66") && d.length >= 10) d = "0" + d.removePrefix("66")
        return d
    }

    /** International-tolerant compare: same normalised number, or same last 9 digits. */
    fun same(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        return x.length >= 9 && y.length >= 9 && x.takeLast(9) == y.takeLast(9)
    }
}
