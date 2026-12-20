package com.piwza.applejuice.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.telecom.Call
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.R
import com.piwza.applejuice.ui.CallActivity

/** The notification that shows an incoming call (also over the lock screen) and the call in progress. */
object CallNotifier {

    private const val CHANNEL_INCOMING = "incoming_call"
    private const val CHANNEL_ONGOING = "ongoing_call"
    private const val NOTIFICATION_ID = 1001

    fun update(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        try {
            ensureChannels(ctx, nm)
            val ringing = CallManager.ringingCall()
            val current = CallManager.foregroundCall() ?: CallManager.heldCall()
            when {
                current != null -> nm.notify(NOTIFICATION_ID, ongoing(ctx, current))
                ringing != null -> when {
                    // The call screen is up: keep the notification in the shade, no pop-up over the screen.
                    CallManager.callScreenVisible -> nm.notify(NOTIFICATION_ID, incoming(ctx, ringing, quiet = true))
                    // The call screen is still opening: wait, and pop up only if it never shows.
                    CallManager.isPopupHeld() -> Unit
                    else -> nm.notify(NOTIFICATION_ID, incoming(ctx, ringing, quiet = false))
                }
                else -> nm.cancel(NOTIFICATION_ID)
            }
        } catch (e: Exception) {
            AJLog.w("AJ_NOTIFY_FAIL", e)
        }
    }

    private fun incoming(ctx: Context, call: Call, quiet: Boolean): Notification {
        val pending = CallManager.pendingCall === call
        val seconds = CallManager.pendingSecondsLeft().coerceAtLeast(0)
        val text = if (pending) {
            ctx.getString(R.string.notif_auto_answer, seconds)
        } else {
            ctx.getString(R.string.incoming_call)
        }
        val builder = Notification.Builder(ctx, if (quiet) CHANNEL_ONGOING else CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(CallManager.displayName(ctx, call))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(screenIntent(ctx, null))
        if (!quiet) builder.setFullScreenIntent(screenIntent(ctx, null), true)
        builder
            .addAction(broadcastAction(ctx, R.drawable.ic_call_end, R.string.decline, CallActionReceiver.ACTION_DECLINE))
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, R.drawable.ic_call),
                    ctx.getString(R.string.answer),
                    screenIntent(ctx, CallActivity.ACTION_ANSWER),
                ).build(),
            )
        if (pending) {
            builder.addAction(
                broadcastAction(ctx, R.drawable.ic_close, R.string.cancel_auto, CallActionReceiver.ACTION_CANCEL_AUTO),
            )
            builder.setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(System.currentTimeMillis() + seconds * 1000L)
                .setShowWhen(true)
        }
        return builder.build()
    }

    private fun ongoing(ctx: Context, call: Call): Notification {
        val state = CallManager.stateOf(call)
        val text = when (state) {
            Call.STATE_ACTIVE -> ctx.getString(R.string.in_call)
            Call.STATE_HOLDING -> ctx.getString(R.string.on_hold)
            else -> ctx.getString(R.string.dialing)
        }
        val builder = Notification.Builder(ctx, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(CallManager.displayName(ctx, call))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(screenIntent(ctx, null))
            .addAction(broadcastAction(ctx, R.drawable.ic_call_end, R.string.hang_up, CallActionReceiver.ACTION_HANGUP))
        val connectedAt = call.details?.connectTimeMillis ?: 0L
        if (state == Call.STATE_ACTIVE && connectedAt > 0L) {
            builder.setUsesChronometer(true).setWhen(connectedAt).setShowWhen(true)
        }
        return builder.build()
    }

    private fun screenIntent(ctx: Context, action: String?): PendingIntent {
        val intent = Intent(ctx, CallActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val requestCode = if (action == null) 10 else 11
        return PendingIntent.getActivity(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun broadcastAction(ctx: Context, icon: Int, title: Int, action: String): Notification.Action {
        val intent = Intent(ctx, CallActionReceiver::class.java).setAction(action)
        val pi = PendingIntent.getBroadcast(
            ctx,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(Icon.createWithResource(ctx, icon), ctx.getString(title), pi).build()
    }

    private fun ensureChannels(ctx: Context, nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_INCOMING) == null) {
            // Telecom plays the ringtone itself, so the channel stays silent.
            val channel = NotificationChannel(
                CHANNEL_INCOMING,
                ctx.getString(R.string.channel_incoming),
                NotificationManager.IMPORTANCE_HIGH,
            )
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(channel)
        }
        if (nm.getNotificationChannel(CHANNEL_ONGOING) == null) {
            val channel = NotificationChannel(
                CHANNEL_ONGOING,
                ctx.getString(R.string.channel_ongoing),
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(channel)
        }
    }
}
