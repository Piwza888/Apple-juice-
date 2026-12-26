package com.piwza.applejuice.ui

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.R
import com.piwza.applejuice.call.CallManager

/** Dial pad. Also opens when another app asks to dial a number (tel: links, contacts). */
class DialerActivity : Activity() {

    private lateinit var txtNumber: TextView
    private lateinit var callButtons: LinearLayout
    private lateinit var btnSaveContact: View
    private var telecom: TelecomManager? = null

    private val number = StringBuilder()
    private var waitingForPermission = false
    private var waitingHandle: PhoneAccountHandle? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dialer)
        telecom = getSystemService(TelecomManager::class.java)
        txtNumber = findViewById(R.id.txtNumber)
        callButtons = findViewById(R.id.callButtons)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnHistory).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        findViewById<View>(R.id.btnContacts).setOnClickListener {
            startActivity(Intent(this, ContactsActivity::class.java))
        }
        btnSaveContact = findViewById(R.id.btnSaveContact)
        btnSaveContact.setOnClickListener {
            if (number.isNotEmpty()) ContactActions.addContact(this, number.toString())
        }
        val backspace = findViewById<ImageButton>(R.id.btnBackspace)
        backspace.setOnClickListener {
            if (number.isNotEmpty()) {
                number.deleteCharAt(number.length - 1)
                render()
            }
        }
        backspace.setOnLongClickListener {
            number.setLength(0)
            render()
            true
        }
        txtNumber.setOnLongClickListener {
            pasteNumber()
            true
        }
        Keypad.build(
            grid = findViewById<GridLayout>(R.id.gridKeys),
            textColor = getColor(R.color.text),
            subColor = getColor(R.color.text2),
            keyHeightDp = 68,
            textSizeSp = 30f,
            onKey = { key ->
                number.append(key)
                render()
            },
            onLongZero = {
                if (number.isNotEmpty() && number.last() == '0') number.deleteCharAt(number.length - 1)
                number.append('+')
                render()
            },
        )
        readIntent(intent)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        buildCallButtons()
    }

    private fun readIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "tel") {
            number.setLength(0)
            number.append(cleanNumber(data.schemeSpecificPart.orEmpty()))
        }
    }

    private fun render() {
        txtNumber.text = number.toString()
        btnSaveContact.visibility = if (number.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun pasteNumber() {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        val cleaned = cleanNumber(text)
        if (cleaned.isNotEmpty()) {
            number.setLength(0)
            number.append(cleaned)
            render()
            toast(R.string.pasted)
        }
    }

    // ------------------------------------------------------------ SIM / call buttons

    private fun callAccounts(): List<PhoneAccountHandle> {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        return try {
            telecom?.callCapablePhoneAccounts ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private fun buildCallButtons() {
        callButtons.removeAllViews()
        val accounts = callAccounts()
        if (accounts.size >= 2) {
            accounts.take(2).forEachIndexed { index, handle ->
                val id = if (index == 0) R.id.btnCall1 else R.id.btnCall2
                callButtons.addView(callButton(id, CallManager.accountLabel(this, handle, index), handle))
            }
        } else {
            callButtons.addView(callButton(R.id.btnCall1, null, null))
        }
    }

    private fun callButton(id: Int, label: String?, handle: PhoneAccountHandle?): View {
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        val button = ImageButton(this)
        button.id = id
        button.setImageResource(R.drawable.ic_call)
        button.setBackgroundResource(R.drawable.bg_circle_green)
        button.imageTintList = ColorStateList.valueOf(Color.WHITE)
        button.scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = dp(20)
        button.setPadding(pad, pad, pad, pad)
        button.contentDescription = label ?: getString(R.string.call)
        button.setOnClickListener { placeCall(handle) }
        column.addView(button, LinearLayout.LayoutParams(dp(72), dp(72)))

        if (label != null) {
            val text = TextView(this)
            text.text = label
            text.gravity = Gravity.CENTER
            text.setTextColor(getColor(R.color.text2))
            text.textSize = 13f
            text.maxLines = 1
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            params.topMargin = dp(6)
            column.addView(text, params)
        }
        return column
    }

    // ------------------------------------------------------------ calling

    private fun placeCall(handle: PhoneAccountHandle?) {
        val dial = number.toString()
        if (dial.isEmpty()) {
            toast(R.string.type_number_first)
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            waitingForPermission = true
            waitingHandle = handle
            requestPermissions(
                arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE),
                REQ_CALL,
            )
            return
        }
        try {
            val extras = Bundle()
            if (handle != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            telecom?.placeCall(Uri.fromParts("tel", dial, null), extras)
            AJLog.i("AJ_DIAL key=${com.piwza.applejuice.PhoneNumbers.normalize(dial)}")
            number.setLength(0)
            render()
        } catch (e: SecurityException) {
            toast(R.string.need_call_permission)
        } catch (e: Exception) {
            AJLog.w("AJ_DIAL_FAIL", e)
            toast(R.string.call_failed)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CALL || !waitingForPermission) return
        waitingForPermission = false
        buildCallButtons()
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            placeCall(waitingHandle)
        } else {
            toast(R.string.need_call_permission)
        }
    }

    private fun cleanNumber(raw: String): String {
        val out = StringBuilder()
        for (c in Uri.decode(raw)) {
            val digit = Character.digit(c, 10)
            when {
                digit >= 0 -> out.append('0' + digit)
                c == '+' || c == '*' || c == '#' || c == ',' || c == ';' -> out.append(c)
            }
        }
        return out.toString()
    }

    companion object {
        private const val REQ_CALL = 1
    }
}
