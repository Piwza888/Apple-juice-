package com.piwza.applejuice.call

import android.telecom.CallAudioState

enum class AudioRoute { EARPIECE, SPEAKER, WIRED_HEADSET, BLUETOOTH, STREAMING, UNKNOWN }

object AudioRoutes {

    fun fromAudioState(route: Int): AudioRoute = when (route) {
        CallAudioState.ROUTE_EARPIECE -> AudioRoute.EARPIECE
        CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
        CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
        ROUTE_STREAMING -> AudioRoute.STREAMING
        else -> AudioRoute.UNKNOWN
    }

    fun fromMask(mask: Int): Set<AudioRoute> {
        val routes = LinkedHashSet<AudioRoute>()
        if (mask and CallAudioState.ROUTE_EARPIECE != 0) routes.add(AudioRoute.EARPIECE)
        if (mask and CallAudioState.ROUTE_SPEAKER != 0) routes.add(AudioRoute.SPEAKER)
        if (mask and CallAudioState.ROUTE_WIRED_HEADSET != 0) routes.add(AudioRoute.WIRED_HEADSET)
        if (mask and CallAudioState.ROUTE_BLUETOOTH != 0) routes.add(AudioRoute.BLUETOOTH)
        if (mask and ROUTE_STREAMING != 0) routes.add(AudioRoute.STREAMING)
        return routes
    }

    /** CallAudioState.ROUTE_STREAMING, added in Android 14. */
    private const val ROUTE_STREAMING = 0x10
}
