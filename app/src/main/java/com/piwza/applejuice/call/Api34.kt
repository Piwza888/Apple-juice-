package com.piwza.applejuice.call

import android.annotation.TargetApi
import android.os.OutcomeReceiver
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import com.piwza.applejuice.AJLog

/** Android 14+ call-audio API. Only used after an SDK check. */
@TargetApi(34)
internal object Api34 {

    fun routeOf(endpoint: CallEndpoint): AudioRoute = when (endpoint.endpointType) {
        CallEndpoint.TYPE_EARPIECE -> AudioRoute.EARPIECE
        CallEndpoint.TYPE_SPEAKER -> AudioRoute.SPEAKER
        CallEndpoint.TYPE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        CallEndpoint.TYPE_BLUETOOTH -> AudioRoute.BLUETOOTH
        CallEndpoint.TYPE_STREAMING -> AudioRoute.STREAMING
        else -> AudioRoute.UNKNOWN
    }

    fun find(endpoints: List<Any>, route: AudioRoute): Any? =
        endpoints.firstOrNull { it is CallEndpoint && routeOf(it) == route }

    fun nameOf(endpoints: List<Any>, route: AudioRoute): String? {
        val endpoint = find(endpoints, route) as? CallEndpoint ?: return null
        return endpoint.endpointName.toString().takeIf { it.isNotBlank() }
    }

    fun request(service: InCallService, endpoint: Any) {
        val target = endpoint as? CallEndpoint ?: return
        service.requestCallEndpointChange(
            target,
            service.mainExecutor,
            object : OutcomeReceiver<Void?, CallEndpointException> {
                override fun onResult(result: Void?) {
                    AJLog.i("AJ_ENDPOINT_OK ${routeOf(target)}")
                }

                override fun onError(error: CallEndpointException) {
                    AJLog.w("AJ_ENDPOINT_ERROR ${routeOf(target)} code=${error.code}")
                }
            },
        )
    }
}
