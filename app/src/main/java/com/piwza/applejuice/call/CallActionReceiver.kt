package com.piwza.applejuice.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Buttons in the call notification that don't need to open a screen. */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> CallManager.ringingCall()?.let { CallManager.reject(it) }
            ACTION_HANGUP -> (CallManager.foregroundCall() ?: CallManager.heldCall())?.let { CallManager.hangup(it) }
            ACTION_CANCEL_AUTO -> CallManager.cancelAutoAnswer()
        }
    }

    companion object {
        const val ACTION_DECLINE = "com.piwza.applejuice.action.DECLINE"
        const val ACTION_HANGUP = "com.piwza.applejuice.action.HANGUP"
        const val ACTION_CANCEL_AUTO = "com.piwza.applejuice.action.CANCEL_AUTO"
    }
}
