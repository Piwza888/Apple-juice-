package com.piwza.applejuice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Watches call state of SIM slot 0 (SIM 1) only, via a subscription-specific TelephonyManager.
 * Calls on SIM 2 never reach this listener. Non-whitelisted callers are never touched.
 */
@Suppress("DEPRECATION")
class CallWatcherService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var tm: TelephonyManager? = null
    private var listener: PhoneStateListener? = null

    private var ringNumber = ""
    private var ringHandled = false
    private var matched = false
    private var answeredByUs = false
    private var answerFailed = false
    private var ringing = false
    private var offhookAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(this)
        startAsForeground("กำลังเริ่มระบบ…")
        register()
        return START_STICKY
    }

    override fun onDestroy() {
        unregister()
        super.onDestroy()
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun startAsForeground(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("aj", "Apple Juice", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, "aj")
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Apple Juice: Auto Answer ทำงานอยู่")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    private fun register() {
        unregister()
        if (!has(Manifest.permission.READ_PHONE_STATE) || !has(Manifest.permission.READ_CALL_LOG)) {
            startAsForeground("ยังไม่ได้รับสิทธิ์ (Phone / Call log)")
            return
        }
        val sm = getSystemService(SubscriptionManager::class.java)
        val info = try { sm.getActiveSubscriptionInfoForSimSlotIndex(0) } catch (_: SecurityException) { null }
        if (info == null) {
            startAsForeground("ไม่พบ SIM 1")
            return
        }
        val manager = getSystemService(TelephonyManager::class.java).createForSubscriptionId(info.subscriptionId)
        val l = object : PhoneStateListener() {
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                handleState(state, phoneNumber)
            }
        }
        manager.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        tm = manager
        listener = l
        startAsForeground("เฝ้าสายเข้า SIM 1")
    }

    private fun unregister() {
        listener?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) }
        listener = null
        tm = null
    }

    private fun handleState(state: Int, number: String?) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                ringing = true
                if (!number.isNullOrBlank()) ringNumber = number
                if (!ringHandled && ringNumber.isNotBlank()) {
                    ringHandled = true
                    onRing(ringNumber)
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                ringing = false
                if (answeredByUs && offhookAt == 0L) {
                    offhookAt = System.currentTimeMillis()
                    if (Store.speaker) handler.postDelayed({ enableSpeaker() }, 700)
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                ringing = false
                finishCall()
            }
        }
    }

    private fun onRing(number: String) {
        if (!Store.enabled) return
        val entry = Store.whitelist().firstOrNull { it.enabled && PhoneUtil.same(it.number, number) } ?: return
        matched = true
        handler.postDelayed({
            if (ringing && Store.enabled) answer(number)
        }, Store.delaySec * 1000L)
    }

    private fun answer(number: String) {
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            answerFailed = true
            return
        }
        try {
            getSystemService(TelecomManager::class.java).acceptRingingCall()
            answeredByUs = true
        } catch (e: Exception) {
            answerFailed = true
        }
    }

    private fun enableSpeaker() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                am.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { am.setCommunicationDevice(it) }
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
        } catch (_: Exception) { }
    }

    private fun finishCall() {
        if (matched) {
            val status = when {
                answeredByUs -> "รับสายแล้ว"
                answerFailed -> "รับสายไม่สำเร็จ (ระบบไม่อนุญาต/ไม่มีสิทธิ์)"
                else -> "ผู้โทรวางสายก่อนถึงเวลารับ"
            }
            val dur = if (offhookAt > 0) ((System.currentTimeMillis() - offhookAt) / 1000).toInt() else 0
            Store.addHistory(Hist(ringNumber, System.currentTimeMillis(), status, dur, 1))
        }
        ringNumber = ""; ringHandled = false; matched = false
        answeredByUs = false; answerFailed = false; offhookAt = 0L
    }
}
