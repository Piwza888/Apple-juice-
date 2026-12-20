package com.piwza.applejuice.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.call.AudioRoute
import com.piwza.applejuice.call.CallManager

/** Incoming-call and in-call screen. Shows over the lock screen. */
class CallActivity : Activity(), CallManager.Listener {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var txtState: TextView
    private lateinit var txtName: TextView
    private lateinit var txtNumber: TextView
    private lateinit var boxAuto: View
    private lateinit var txtAuto: TextView
    private lateinit var boxSim: View
    private lateinit var simButtons: LinearLayout
    private lateinit var boxOther: View
    private lateinit var txtOther: TextView
    private lateinit var btnOtherAnswer: Button
    private lateinit var btnOtherDecline: Button
    private lateinit var boxKeypad: View
    private lateinit var txtDtmf: TextView
    private lateinit var rowControls: View
    private lateinit var rowRinging: View
    private lateinit var btnEnd: View
    private lateinit var btnMute: ImageButton
    private lateinit var btnSpeaker: ImageButton
    private lateinit var btnKeypad: ImageButton
    private lateinit var txtAutoHint: TextView
    private lateinit var txtSpeakerLabel: TextView

    private var keypadOpen = false
    private var closing = false
    private var simButtonsFor: Call? = null

    private val ticker = object : Runnable {
        override fun run() {
            updateTimers()
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_call)

        txtState = findViewById(R.id.txtState)
        txtName = findViewById(R.id.txtName)
        txtNumber = findViewById(R.id.txtNumber)
        boxAuto = findViewById(R.id.boxAuto)
        txtAuto = findViewById(R.id.txtAuto)
        boxSim = findViewById(R.id.boxSim)
        simButtons = findViewById(R.id.simButtons)
        boxOther = findViewById(R.id.boxOther)
        txtOther = findViewById(R.id.txtOther)
        btnOtherAnswer = findViewById(R.id.btnOtherAnswer)
        btnOtherDecline = findViewById(R.id.btnOtherDecline)
        boxKeypad = findViewById(R.id.boxKeypad)
        txtDtmf = findViewById(R.id.txtDtmf)
        rowControls = findViewById(R.id.rowControls)
        rowRinging = findViewById(R.id.rowRinging)
        btnEnd = findViewById(R.id.btnEnd)
        btnMute = findViewById(R.id.btnMute)
        btnSpeaker = findViewById(R.id.btnSpeaker)
        btnKeypad = findViewById(R.id.btnKeypad)
        txtAutoHint = findViewById(R.id.txtAutoHint)
        txtSpeakerLabel = findViewById(R.id.txtSpeakerLabel)

        findViewById<View>(R.id.btnAnswer).setOnClickListener {
            CallManager.ringingCall()?.let { CallManager.answer(it) }
        }
        findViewById<View>(R.id.btnDecline).setOnClickListener {
            CallManager.ringingCall()?.let { CallManager.reject(it) }
        }
        findViewById<View>(R.id.btnCancelAuto).setOnClickListener { CallManager.cancelAutoAnswer() }
        btnEnd.setOnClickListener { CallManager.primaryCall()?.let { CallManager.hangup(it) } }
        btnMute.setOnClickListener { CallManager.setMuted(!CallManager.isMuted) }
        btnSpeaker.setOnClickListener { onSoundButton() }
        btnKeypad.setOnClickListener {
            keypadOpen = !keypadOpen
            render()
        }
        Keypad.build(
            grid = findViewById<GridLayout>(R.id.gridDtmf),
            textColor = Color.WHITE,
            subColor = getColor(R.color.call_text2),
            keyHeightDp = 56,
            textSizeSp = 26f,
            onKey = { key ->
                CallManager.primaryCall()?.let { CallManager.playDtmf(it, key) }
                txtDtmf.append(key.toString())
            },
        )
        handleAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAction(intent)
    }

    /** "Answer" from the notification opens this screen with ACTION_ANSWER. */
    private fun handleAction(intent: Intent?) {
        if (intent == null || intent.action != ACTION_ANSWER) return
        CallManager.ringingCall()?.let { CallManager.answer(it) }
        intent.action = null
    }

    override fun onStart() {
        super.onStart()
        CallManager.addListener(this)
        render()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        CallManager.setCallScreenVisible(true)
    }

    override fun onStop() {
        CallManager.removeListener(this)
        handler.removeCallbacks(ticker)
        // Screen switched off (power button, ear sensor): the person did not leave the call screen.
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (isFinishing || screenOn) CallManager.setCallScreenVisible(false)
        super.onStop()
    }

    override fun onDestroy() {
        CallManager.setCallScreenVisible(false)
        super.onDestroy()
    }

    override fun onCallStateChanged() {
        render()
    }

    private fun render() {
        if (CallManager.calls.isEmpty()) {
            closeSoon()
            return
        }
        closing = false
        val primary = CallManager.primaryCall() ?: return
        val state = CallManager.stateOf(primary)

        val name = CallManager.displayName(this, primary)
        val number = CallManager.displayNumber(primary)
        txtName.text = name
        txtNumber.text = number
        txtNumber.visibility = if (number.isNotEmpty() && number != name) View.VISIBLE else View.GONE

        val ringing = state == Call.STATE_RINGING
        val choosingSim = state == Call.STATE_SELECT_PHONE_ACCOUNT
        val ended = state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING
        rowRinging.visibility = if (ringing) View.VISIBLE else View.GONE
        rowControls.visibility = if (!ringing && !choosingSim && !ended) View.VISIBLE else View.GONE
        btnEnd.visibility = if (!ringing && !ended) View.VISIBLE else View.GONE
        boxAuto.visibility = if (CallManager.pendingCall === primary) View.VISIBLE else View.GONE

        if (choosingSim) showSimChoice(primary) else boxSim.visibility = View.GONE
        showOtherCall(primary)

        btnSpeaker.isActivated = CallManager.route == AudioRoute.SPEAKER
        txtSpeakerLabel.text = if (hasHeadsetChoice()) {
            CallManager.routeName(this, CallManager.route)
        } else {
            getString(R.string.speaker)
        }
        if (boxAuto.visibility == View.VISIBLE) {
            val earpiece = Settings.get(this).autoRoute == Settings.AutoRoute.EARPIECE
            txtAutoHint.setText(if (earpiece) R.string.auto_answer_hint_earpiece else R.string.auto_answer_hint)
        }
        btnMute.isActivated = CallManager.isMuted
        btnKeypad.isActivated = keypadOpen
        boxKeypad.visibility = if (keypadOpen && rowControls.visibility == View.VISIBLE) View.VISIBLE else View.GONE

        updateTimers()
    }

    private fun hasHeadsetChoice(): Boolean = CallManager.availableRoutes.any {
        it == AudioRoute.BLUETOOTH || it == AudioRoute.WIRED_HEADSET
    }

    /** Speaker button: a plain on/off switch, or a short menu when headphones are connected too. */
    private fun onSoundButton() {
        if (!hasHeadsetChoice()) {
            CallManager.toggleSpeakerByUser()
            return
        }
        val order = listOf(AudioRoute.BLUETOOTH, AudioRoute.WIRED_HEADSET, AudioRoute.SPEAKER, AudioRoute.EARPIECE)
            .filter { it in CallManager.availableRoutes }
        val menu = PopupMenu(this, btnSpeaker)
        order.forEachIndexed { index, target ->
            val item = menu.menu.add(0, index, index, CallManager.routeName(this, target))
            item.isCheckable = true
            item.isChecked = CallManager.route == target
        }
        menu.setOnMenuItemClickListener { item ->
            order.getOrNull(item.itemId)?.let { CallManager.chooseRouteByUser(it) }
            true
        }
        menu.show()
    }

    /** A second call: either one ringing while we talk, or one on hold. */
    private fun showOtherCall(primary: Call) {
        val ringing = CallManager.ringingCall()
        val held = CallManager.heldCall()
        when {
            ringing != null && ringing !== primary -> {
                boxOther.visibility = View.VISIBLE
                txtOther.text = getString(R.string.waiting_call, CallManager.displayName(this, ringing))
                btnOtherDecline.visibility = View.VISIBLE
                btnOtherDecline.setOnClickListener { CallManager.reject(ringing) }
                btnOtherAnswer.setText(R.string.answer)
                btnOtherAnswer.setOnClickListener { CallManager.answer(ringing) }
            }
            held != null && held !== primary -> {
                boxOther.visibility = View.VISIBLE
                txtOther.text = getString(R.string.held_call, CallManager.displayName(this, held))
                btnOtherDecline.visibility = View.GONE
                btnOtherAnswer.setText(R.string.swap)
                btnOtherAnswer.setOnClickListener { CallManager.unhold(held) }
            }
            else -> boxOther.visibility = View.GONE
        }
    }

    private fun showSimChoice(call: Call) {
        boxSim.visibility = View.VISIBLE
        if (simButtonsFor === call && simButtons.childCount > 0) return
        simButtonsFor = call
        simButtons.removeAllViews()
        val handles = CallManager.availableAccounts(this, call)
        handles.forEachIndexed { index, handle ->
            val button = Button(this, null, 0, R.style.CallPillButton)
            button.text = CallManager.accountLabel(this, handle, index)
            button.setOnClickListener { CallManager.selectAccount(call, handle) }
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            params.marginStart = dp(4)
            params.marginEnd = dp(4)
            simButtons.addView(button, params)
        }
    }

    private fun updateTimers() {
        val primary = CallManager.primaryCall() ?: return
        val state = CallManager.stateOf(primary)
        val stateText = when (state) {
            Call.STATE_RINGING -> getString(R.string.incoming_call)
            Call.STATE_NEW, Call.STATE_DIALING, Call.STATE_CONNECTING -> getString(R.string.dialing)
            Call.STATE_ACTIVE -> {
                val connectedAt = primary.details?.connectTimeMillis ?: 0L
                if (connectedAt > 0L) {
                    DateUtils.formatElapsedTime(maxOf(0L, (System.currentTimeMillis() - connectedAt) / 1000L))
                } else {
                    getString(R.string.in_call)
                }
            }
            Call.STATE_HOLDING -> getString(R.string.on_hold)
            Call.STATE_SELECT_PHONE_ACCOUNT -> getString(R.string.choose_sim)
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> getString(R.string.call_ended)
            else -> ""
        }
        // Only touch the text when it changes, so the screen stays idle between ticks.
        if (txtState.text.toString() != stateText) txtState.text = stateText
        if (CallManager.pendingCall === primary) {
            val autoText = getString(R.string.auto_answer_in, CallManager.pendingSecondsLeft())
            if (txtAuto.text.toString() != autoText) txtAuto.text = autoText
        }
    }

    private fun closeSoon() {
        if (closing) return
        closing = true
        txtState.setText(R.string.call_ended)
        for (view in listOf(rowRinging, rowControls, btnEnd, boxAuto, boxOther, boxKeypad, boxSim)) {
            view.visibility = View.GONE
        }
        handler.postDelayed({
            if (CallManager.calls.isEmpty()) {
                finishAndRemoveTask()
            } else {
                closing = false
                render()
            }
        }, 900L)
    }

    companion object {
        const val ACTION_ANSWER = "com.piwza.applejuice.action.ANSWER"
    }
}
