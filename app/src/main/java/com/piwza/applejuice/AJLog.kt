package com.piwza.applejuice

import android.util.Log

/** All app logs use one tag so they are easy to read with `adb logcat -s AppleJuice`. */
object AJLog {
    const val TAG = "AppleJuice"

    fun i(message: String) {
        Log.i(TAG, message)
    }

    fun w(message: String, error: Throwable? = null) {
        Log.w(TAG, message, error)
    }
}
