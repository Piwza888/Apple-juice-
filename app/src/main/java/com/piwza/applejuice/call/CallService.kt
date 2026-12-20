package com.piwza.applejuice.call

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import com.piwza.applejuice.AJLog

/**
 * Telecom binds this service while there is at least one call, because
 * the app is the default phone app. Everything is handed to CallManager.
 */
class CallService : InCallService() {

    override fun onCreate() {
        super.onCreate()
        AJLog.i("AJ_SERVICE created")
        CallManager.attach(this)
    }

    override fun onDestroy() {
        AJLog.i("AJ_SERVICE destroyed")
        CallManager.detach(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.onCallAdded(this, call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        CallManager.onCallRemoved(call)
    }

    @Deprecated("Deprecated in Android 14, still delivered on older versions")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallManager.onAudioStateChanged(audioState)
    }

    // Android 14+
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        CallManager.onEndpointChanged(Api34.routeOf(callEndpoint))
    }

    // Android 14+
    override fun onAvailableCallEndpointsChanged(availableEndpoints: List<CallEndpoint>) {
        CallManager.onAvailableEndpoints(
            availableEndpoints.toList(),
            availableEndpoints.map { Api34.routeOf(it) }.toSet(),
        )
    }

    // Android 14+
    override fun onMuteStateChanged(isMuted: Boolean) {
        CallManager.onMuteChanged(isMuted)
    }
}
