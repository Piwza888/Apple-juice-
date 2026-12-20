package com.piwza.applejuice.call

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.AutoAnswerPolicy
import com.piwza.applejuice.PhoneNumbers
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.ui.CallActivity

/**
 * Keeps every live call, the audio route and the pending auto-answer in one place.
 * Telecom and the screens both use it on the main thread.
 */
object CallManager {

    fun interface Listener {
        fun onCallStateChanged()
    }

    private const val MIN_ANSWER_DELAY_MS = 300L
    private const val MAX_ROUTE_ATTEMPTS = 4
    private const val ROUTE_RETRY_MS = 800L
    /** After an auto-answer, keep an eye on the sound route this long in case the phone moves it back. */
    private const val ROUTE_WATCH_MS = 6000L

    /** How long a new incoming call waits for the call screen before falling back to a pop-up notification. */
    private const val SCREEN_GRACE_MS = 1500L

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<Listener>()

    private var service: InCallService? = null
    private var appContext: Context? = null

    /** Live calls, in the order Telecom added them. */
    val calls = ArrayList<Call>()

    var route: AudioRoute = AudioRoute.UNKNOWN
        private set
    var availableRoutes: Set<AudioRoute> = emptySet()
        private set
    var isMuted: Boolean = false
        private set
    private var endpoints: List<Any> = emptyList()

    /** The call waiting to be answered automatically, if any. */
    var pendingCall: Call? = null
        private set
    private var pendingAnswerAt = 0L
    private val evaluated = HashSet<Call>()
    private val autoAnswered = HashSet<Call>()
    private val routeHandled = HashSet<Call>()
    private var routeAttempts = 0
    private var routeWatchUntil = 0L
    private var userChoseRoute = false

    /** Where the sound should go for the call the app answered by itself (from the settings). */
    private var autoTarget = AudioRoute.SPEAKER
    private var autoVolumeStep = 0
    private var volumeSetFor: Call? = null
    private var volumeToRestore: Int? = null

    private var proximityLock: PowerManager.WakeLock? = null

    /** True while the call screen is showing; the notification then stays quiet instead of popping up over it. */
    var callScreenVisible = false
        private set
    private var popupHeldUntil = 0L

    private val answerRunnable = Runnable { performAutoAnswer() }
    private val routeRunnable = Runnable { ensureAutoRoute() }
    private val refreshRunnable = Runnable { refresh() }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            val cause = if (state == Call.STATE_DISCONNECTED) " cause=${disconnectCause(call)}" else ""
            AJLog.i("AJ_STATE ${describe(call)} state=${stateName(state)}$cause")
            onStateChangedInternal(call, state)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            refresh()
        }
    }

    // ---------------------------------------------------------------- service events

    fun attach(svc: InCallService) {
        service = svc
        appContext = svc.applicationContext
    }

    fun detach(svc: InCallService) {
        if (service !== svc) return
        service = null
        clearPending()
        handler.removeCallbacks(routeRunnable)
        restoreAutoVolume()
        releaseProximity()
    }

    fun onCallAdded(svc: InCallService, call: Call) {
        attach(svc)
        if (calls.none { it === call }) calls.add(call)
        call.registerCallback(callCallback)
        val state = stateOf(call)
        AJLog.i("AJ_ADDED ${describe(call)} state=${stateName(state)}")
        if (state == Call.STATE_RINGING) {
            maybeAutoAnswer(call)
            // Give the call screen a moment to appear; only if it doesn't, pop up the notification.
            popupHeldUntil = SystemClock.elapsedRealtime() + SCREEN_GRACE_MS
            handler.removeCallbacks(refreshRunnable)
            handler.postDelayed(refreshRunnable, SCREEN_GRACE_MS + 50L)
        }
        refresh()
        openCallScreen(svc)
    }

    fun setCallScreenVisible(visible: Boolean) {
        if (callScreenVisible == visible) return
        callScreenVisible = visible
        refresh()
    }

    /** True for a short time after a call arrives, while the call screen is opening. */
    fun isPopupHeld(): Boolean = SystemClock.elapsedRealtime() < popupHeldUntil

    fun onCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        calls.removeAll { it === call }
        if (pendingCall === call) clearPending()
        evaluated.remove(call)
        autoAnswered.remove(call)
        routeHandled.remove(call)
        if (volumeSetFor === call) restoreAutoVolume()
        AJLog.i("AJ_REMOVED ${describe(call)}")
        if (calls.isEmpty()) {
            handler.removeCallbacks(routeRunnable)
            isMuted = false
            userChoseRoute = false
            routeWatchUntil = 0L
        }
        refresh()
    }

    fun onAudioStateChanged(state: CallAudioState?) {
        if (state == null) return
        route = AudioRoutes.fromAudioState(state.route)
        if (Build.VERSION.SDK_INT < 34 || endpoints.isEmpty()) {
            availableRoutes = AudioRoutes.fromMask(state.supportedRouteMask)
        }
        isMuted = state.isMuted
        AJLog.i("AJ_ROUTE route=$route available=$availableRoutes muted=$isMuted")
        watchAutoRoute()
        refresh()
    }

    fun onEndpointChanged(newRoute: AudioRoute) {
        route = newRoute
        AJLog.i("AJ_ROUTE route=$route")
        watchAutoRoute()
        refresh()
    }

    fun onAvailableEndpoints(list: List<Any>, routes: Set<AudioRoute>) {
        endpoints = list
        availableRoutes = routes
        AJLog.i("AJ_ROUTES available=$routes")
        refresh()
    }

    fun onMuteChanged(muted: Boolean) {
        isMuted = muted
        refresh()
    }

    private fun onStateChangedInternal(call: Call, state: Int) {
        when (state) {
            Call.STATE_RINGING -> maybeAutoAnswer(call)
            Call.STATE_ACTIVE ->
                if (call in autoAnswered && call !in routeHandled) startAutoRoute()
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> {
                if (pendingCall === call) clearPending()
                // Put the call volume back while the call's sound device is still in use.
                if (volumeSetFor === call) restoreAutoVolume()
            }
        }
        // Another call got going while one was waiting to be auto-answered: leave it to the person.
        val pending = pendingCall
        if (pending != null && pending !== call && state in BUSY_STATES) {
            AJLog.i("AJ_CANCEL ${describe(pending)} reason=busy")
            clearPending()
        }
        refresh()
    }

    // ---------------------------------------------------------------- auto-answer

    private fun maybeAutoAnswer(call: Call) {
        val ctx = appContext ?: return
        if (!evaluated.add(call)) return
        val settings = Settings.get(ctx)
        val decision = AutoAnswerPolicy.decide(
            enabled = settings.enabled,
            incomingNumber = numberOf(call),
            numberHidden = isHidden(call),
            allowedNumbers = settings.numbers().map { it.number },
            hasOtherCall = hasOtherCall(call),
        )
        AJLog.i("AJ_DECISION ${describe(call)} decision=$decision")
        if (decision != AutoAnswerPolicy.Decision.ANSWER) return
        val delayMs = maxOf(settings.delaySec * 1000L, MIN_ANSWER_DELAY_MS)
        pendingCall = call
        pendingAnswerAt = SystemClock.elapsedRealtime() + delayMs
        handler.removeCallbacks(answerRunnable)
        handler.postDelayed(answerRunnable, delayMs)
    }

    private fun performAutoAnswer() {
        val call = pendingCall ?: return
        clearPending()
        when {
            stateOf(call) != Call.STATE_RINGING -> AJLog.i("AJ_SKIP ${describe(call)} reason=not_ringing")
            hasOtherCall(call) -> AJLog.i("AJ_SKIP ${describe(call)} reason=busy")
            else -> {
                autoAnswered.add(call)
                appContext?.let { ctx ->
                    val settings = Settings.get(ctx)
                    autoTarget = if (settings.autoRoute == Settings.AutoRoute.EARPIECE) AudioRoute.EARPIECE else AudioRoute.SPEAKER
                    autoVolumeStep = settings.autoVolumeStep
                }
                AJLog.i("AJ_ANSWER ${describe(call)} sound=$autoTarget volumeStep=$autoVolumeStep")
                call.answer(VideoProfile.STATE_AUDIO_ONLY)
            }
        }
        refresh()
    }

    fun cancelAutoAnswer() {
        val call = pendingCall ?: return
        AJLog.i("AJ_CANCEL ${describe(call)} reason=user")
        clearPending()
        refresh()
    }

    private fun clearPending() {
        handler.removeCallbacks(answerRunnable)
        pendingCall = null
        pendingAnswerAt = 0L
    }

    /** Whole seconds left before the pending call is answered, or -1 when nothing is pending. */
    fun pendingSecondsLeft(): Int {
        if (pendingCall == null) return -1
        val ms = pendingAnswerAt - SystemClock.elapsedRealtime()
        return ((ms + 999) / 1000).toInt().coerceAtLeast(0)
    }

    // ---------------------------------------------------------------- sound after an auto-answer

    private fun activeAutoCall(): Call? =
        calls.firstOrNull { it in autoAnswered && stateOf(it) == Call.STATE_ACTIVE }

    private fun startAutoRoute() {
        routeAttempts = 0
        userChoseRoute = false
        routeWatchUntil = SystemClock.elapsedRealtime() + ROUTE_WATCH_MS
        handler.removeCallbacks(routeRunnable)
        // A Bluetooth headset takes a moment to connect; wait so it is not overridden.
        val wait = if (AudioRoute.BLUETOOTH in availableRoutes) 1500L else 400L
        handler.postDelayed(routeRunnable, wait)
    }

    /** Moves the sound of the auto-answered call to the chosen place (loudspeaker or earpiece), then sets its volume. */
    private fun ensureAutoRoute() {
        val call = activeAutoCall() ?: return
        val current = currentRoute()
        when {
            current == autoTarget -> {
                routeHandled.add(call)
                AJLog.i("AJ_ROUTE_OK ${describe(call)} target=$autoTarget")
                applyAutoVolume(call)
            }
            current in HEADSET_ROUTES -> {
                // Headphones in use: the sound stays in them.
                routeHandled.add(call)
                AJLog.i("AJ_ROUTE_SKIP ${describe(call)} target=$autoTarget reason=headset route=$current")
                applyAutoVolume(call)
            }
            availableRoutes.isNotEmpty() && autoTarget !in availableRoutes -> {
                routeHandled.add(call)
                AJLog.i("AJ_ROUTE_SKIP ${describe(call)} target=$autoTarget reason=not_available route=$current")
                applyAutoVolume(call)
            }
            routeAttempts >= MAX_ROUTE_ATTEMPTS -> {
                AJLog.w("AJ_ROUTE_FAIL ${describe(call)} target=$autoTarget route=$current")
                applyAutoVolume(call)
            }
            else -> {
                routeAttempts++
                AJLog.i("AJ_ROUTE_TRY attempt=$routeAttempts target=$autoTarget route=$current")
                requestRoute(autoTarget)
                handler.postDelayed(routeRunnable, ROUTE_RETRY_MS)
            }
        }
    }

    /** Right after an auto-answer the phone may move the sound elsewhere: put it back where it was chosen. */
    private fun watchAutoRoute() {
        if (userChoseRoute) return
        if (route == autoTarget || route == AudioRoute.UNKNOWN || route in HEADSET_ROUTES) return
        if (SystemClock.elapsedRealtime() > routeWatchUntil) return
        if (autoTarget !in availableRoutes) return
        val call = activeAutoCall() ?: return
        if (call !in routeHandled) return // the first round of attempts is still running
        AJLog.i("AJ_ROUTE_REAPPLY ${describe(call)} target=$autoTarget route=$route")
        routeHandled.remove(call)
        routeAttempts = 0
        handler.removeCallbacks(routeRunnable)
        handler.postDelayed(routeRunnable, 300L)
    }

    /** Sets the call volume chosen in the settings, once per auto-answered call, remembering the old level. */
    private fun applyAutoVolume(call: Call) {
        if (autoVolumeStep <= 0 || volumeSetFor === call) return
        val am = appContext?.getSystemService(AudioManager::class.java) ?: return
        try {
            val stream = AudioManager.STREAM_VOICE_CALL
            val max = am.getStreamMaxVolume(stream)
            val min = am.getStreamMinVolume(stream)
            val level = (min + Math.round((max - min) * autoVolumeStep / Settings.MAX_VOLUME_STEP.toFloat()))
                .coerceIn(maxOf(min, 1), max)
            val before = am.getStreamVolume(stream)
            am.setStreamVolume(stream, level, 0)
            volumeSetFor = call
            if (volumeToRestore == null) volumeToRestore = before
            AJLog.i("AJ_VOLUME set=$level max=$max was=$before now=${am.getStreamVolume(stream)}")
        } catch (e: Exception) {
            AJLog.w("AJ_VOLUME_FAIL", e)
        }
    }

    private fun restoreAutoVolume() {
        val previous = volumeToRestore ?: return
        volumeToRestore = null
        volumeSetFor = null
        val am = appContext?.getSystemService(AudioManager::class.java) ?: return
        try {
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, previous, 0)
            AJLog.i("AJ_VOLUME restored=$previous")
        } catch (e: Exception) {
            AJLog.w("AJ_VOLUME_RESTORE_FAIL", e)
        }
    }

    // ---------------------------------------------------------------- sound buttons on the call screen

    /** The speaker button on the call screen. From then on the person's choice wins. */
    fun toggleSpeakerByUser() {
        userChoseRoute = true
        handler.removeCallbacks(routeRunnable)
        setSpeaker(route != AudioRoute.SPEAKER)
    }

    /** A choice from the sound menu (shown when Bluetooth or wired headphones are connected). */
    fun chooseRouteByUser(target: AudioRoute) {
        userChoseRoute = true
        handler.removeCallbacks(routeRunnable)
        requestRoute(target)
    }

    /** A readable name for a sound route, e.g. the Bluetooth headset's own name on Android 14+. */
    fun routeName(ctx: Context, target: AudioRoute): String {
        if (Build.VERSION.SDK_INT >= 34 && target == AudioRoute.BLUETOOTH) {
            Api34.nameOf(endpoints, target)?.let { return it }
        }
        return ctx.getString(
            when (target) {
                AudioRoute.SPEAKER -> R.string.route_speaker
                AudioRoute.EARPIECE -> R.string.route_earpiece
                AudioRoute.WIRED_HEADSET -> R.string.route_wired
                AudioRoute.BLUETOOTH -> R.string.route_bluetooth
                else -> R.string.speaker
            },
        )
    }

    private fun currentRoute(): AudioRoute {
        if (route != AudioRoute.UNKNOWN) return route
        @Suppress("DEPRECATION")
        val state = service?.callAudioState ?: return AudioRoute.UNKNOWN
        return AudioRoutes.fromAudioState(state.route)
    }

    private fun requestRoute(target: AudioRoute) {
        val svc = service ?: return
        AJLog.i("AJ_SET_ROUTE target=$target")
        if (Build.VERSION.SDK_INT >= 34) {
            val endpoint = Api34.find(endpoints, target)
            if (endpoint != null) {
                Api34.request(svc, endpoint)
                return
            }
        }
        val legacy = when (target) {
            AudioRoute.SPEAKER -> CallAudioState.ROUTE_SPEAKER
            AudioRoute.EARPIECE -> CallAudioState.ROUTE_EARPIECE
            AudioRoute.WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
            AudioRoute.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
            else -> return
        }
        @Suppress("DEPRECATION")
        svc.setAudioRoute(legacy)
    }

    fun setSpeaker(on: Boolean) {
        val svc = service ?: return
        AJLog.i("AJ_SET_SPEAKER on=$on")
        if (Build.VERSION.SDK_INT >= 34) {
            val target = if (on) {
                Api34.find(endpoints, AudioRoute.SPEAKER)
            } else {
                Api34.find(endpoints, AudioRoute.WIRED_HEADSET)
                    ?: Api34.find(endpoints, AudioRoute.EARPIECE)
                    ?: Api34.find(endpoints, AudioRoute.BLUETOOTH)
            }
            if (target != null) {
                Api34.request(svc, target)
                return
            }
        }
        @Suppress("DEPRECATION")
        svc.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)
    }

    fun setMuted(muted: Boolean) {
        service?.setMuted(muted)
    }

    // ---------------------------------------------------------------- call controls

    fun answer(call: Call) {
        if (pendingCall === call) clearPending()
        AJLog.i("AJ_USER_ANSWER ${describe(call)}")
        call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun reject(call: Call) {
        if (pendingCall === call) clearPending()
        AJLog.i("AJ_USER_REJECT ${describe(call)}")
        call.reject(false, null)
    }

    fun hangup(call: Call) {
        if (stateOf(call) == Call.STATE_RINGING) {
            reject(call)
        } else {
            AJLog.i("AJ_USER_HANGUP ${describe(call)}")
            call.disconnect()
        }
    }

    fun unhold(call: Call) {
        call.unhold()
    }

    fun selectAccount(call: Call, handle: PhoneAccountHandle) {
        call.phoneAccountSelected(handle, false)
    }

    fun playDtmf(call: Call, digit: Char) {
        call.playDtmfTone(digit)
        handler.postDelayed({ call.stopDtmfTone() }, 180L)
    }

    // ---------------------------------------------------------------- queries for screens

    @Suppress("DEPRECATION")
    fun stateOf(call: Call): Int = call.state

    fun ringingCall(): Call? = calls.firstOrNull { stateOf(it) == Call.STATE_RINGING }

    fun heldCall(): Call? = calls.firstOrNull { stateOf(it) == Call.STATE_HOLDING }

    fun foregroundCall(): Call? = calls.firstOrNull { stateOf(it) in FOREGROUND_STATES }

    /** The call the screen should be about. */
    fun primaryCall(): Call? = foregroundCall() ?: ringingCall() ?: heldCall() ?: calls.lastOrNull()

    fun numberOf(call: Call): String? = call.details?.handle?.schemeSpecificPart

    private fun isHidden(call: Call): Boolean {
        val details = call.details ?: return true
        return details.handle == null || details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
    }

    fun displayName(ctx: Context, call: Call): String {
        val details = call.details
        if (Build.VERSION.SDK_INT >= 30) {
            val contact = details?.contactDisplayName
            if (!contact.isNullOrBlank()) return contact
        }
        val number = numberOf(call)
        if (isHidden(call) || number.isNullOrBlank()) return ctx.getString(R.string.unknown_number)
        val saved = Settings.get(ctx).numbers().firstOrNull {
            it.name.isNotBlank() && PhoneNumbers.matches(it.number, number)
        }
        if (saved != null) return saved.name
        val networkName = details?.callerDisplayName
        if (!networkName.isNullOrBlank() &&
            details.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED
        ) {
            return networkName
        }
        return formatNumber(number)
    }

    fun displayNumber(call: Call): String {
        val number = numberOf(call)
        if (isHidden(call) || number.isNullOrBlank()) return ""
        return formatNumber(number)
    }

    fun formatNumber(number: String): String = PhoneNumberUtils.formatNumber(number, "TH") ?: number

    fun availableAccounts(ctx: Context, call: Call): List<PhoneAccountHandle> {
        val details = call.details
        for (extras in listOf(details?.intentExtras, details?.extras)) {
            @Suppress("DEPRECATION")
            val list = try {
                extras?.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS)
            } catch (e: Exception) {
                null
            }
            if (!list.isNullOrEmpty()) return list
        }
        return try {
            ctx.getSystemService(TelecomManager::class.java)?.callCapablePhoneAccounts ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    fun accountLabel(ctx: Context, handle: PhoneAccountHandle, index: Int): String {
        val sim = ctx.getString(R.string.sim_n, index + 1)
        val label = try {
            ctx.getSystemService(TelecomManager::class.java)?.getPhoneAccount(handle)?.label?.toString()
        } catch (e: Exception) {
            null
        }
        return if (label.isNullOrBlank()) sim else "$sim · $label"
    }

    // ---------------------------------------------------------------- screen, notification, proximity

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun openCallScreen(ctx: Context) {
        try {
            ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            AJLog.w("AJ_UI_FAIL could not open the call screen", e)
        }
    }

    private fun refresh() {
        val ctx = appContext ?: return
        CallNotifier.update(ctx)
        updateProximity(ctx)
        for (listener in listeners.toList()) listener.onCallStateChanged()
    }

    /** Turns the screen off when the phone is held to the ear (earpiece only). */
    private fun updateProximity(ctx: Context) {
        val talking = calls.any { stateOf(it) == Call.STATE_ACTIVE || stateOf(it) == Call.STATE_DIALING }
        if (!(talking && route == AudioRoute.EARPIECE)) {
            releaseProximity()
            return
        }
        if (proximityLock?.isHeld == true) return
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return
        if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        proximityLock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "AppleJuice:proximity").also {
            it.setReferenceCounted(false)
            it.acquire(4 * 60 * 60 * 1000L)
        }
    }

    private fun releaseProximity() {
        proximityLock?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
        proximityLock = null
    }

    // ---------------------------------------------------------------- helpers

    private fun hasOtherCall(call: Call): Boolean =
        calls.any { it !== call && stateOf(it) != Call.STATE_DISCONNECTED && stateOf(it) != Call.STATE_DISCONNECTING }

    /** Why a call ended, as Telecom reports it: code/reason (2 = hung up here, 3 = other side, 1 = error). */
    private fun disconnectCause(call: Call): String {
        val cause = call.details?.disconnectCause ?: return "?"
        return "${cause.code}/${cause.reason ?: ""}"
    }

    private fun describe(call: Call): String {
        val raw = numberOf(call) ?: ""
        return "key=${PhoneNumbers.normalize(raw)} raw=$raw"
    }

    fun stateName(state: Int): String = when (state) {
        Call.STATE_NEW -> "NEW"
        Call.STATE_DIALING -> "DIALING"
        Call.STATE_RINGING -> "RINGING"
        Call.STATE_HOLDING -> "HOLDING"
        Call.STATE_ACTIVE -> "ACTIVE"
        Call.STATE_DISCONNECTED -> "DISCONNECTED"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "SELECT_PHONE_ACCOUNT"
        Call.STATE_CONNECTING -> "CONNECTING"
        Call.STATE_DISCONNECTING -> "DISCONNECTING"
        Call.STATE_PULLING_CALL -> "PULLING_CALL"
        else -> "STATE_$state"
    }

    private val HEADSET_ROUTES = setOf(AudioRoute.WIRED_HEADSET, AudioRoute.BLUETOOTH, AudioRoute.STREAMING)

    private val BUSY_STATES = setOf(
        Call.STATE_ACTIVE,
        Call.STATE_HOLDING,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_PULLING_CALL,
        Call.STATE_SELECT_PHONE_ACCOUNT,
    )

    private val FOREGROUND_STATES = setOf(
        Call.STATE_ACTIVE,
        Call.STATE_DIALING,
        Call.STATE_CONNECTING,
        Call.STATE_PULLING_CALL,
        Call.STATE_SELECT_PHONE_ACCOUNT,
        Call.STATE_NEW,
    )
}
