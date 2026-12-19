package com.piwza.applejuice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Store.init(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Store.enabled) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, CallWatcherService::class.java))
            } catch (_: Exception) { }
        }
    }
}
