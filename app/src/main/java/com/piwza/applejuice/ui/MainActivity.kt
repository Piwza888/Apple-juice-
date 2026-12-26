package com.piwza.applejuice.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings as SystemSettings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import com.piwza.applejuice.AllowedNumber
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.call.CallManager

/** The settings screen: default-phone-app status, on/off, delay and the list of numbers. */
class MainActivity : Activity() {

    private enum class PermissionFix { NONE, NOTIFICATIONS, FULL_SCREEN }

    private lateinit var settings: Settings
    private var roleManager: RoleManager? = null

    private lateinit var imgStatus: ImageView
    private lateinit var txtStatus: TextView
    private lateinit var txtStatusDetail: TextView
    private lateinit var btnSetDefault: Button
    private lateinit var cardPerms: View
    private lateinit var txtPerms: TextView
    private lateinit var switchEnabled: Switch
    private lateinit var txtDelay: TextView
    private lateinit var listNumbers: LinearLayout
    private lateinit var txtEmpty: TextView
    private lateinit var inputNumber: EditText
    private lateinit var radioRoute: RadioGroup
    private lateinit var txtVolume: TextView

    private var roleRequestFailed = false
    private var permissionFix = PermissionFix.NONE
    private var updatingSwitch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        settings = Settings.get(this)
        roleManager = getSystemService(RoleManager::class.java)

        imgStatus = findViewById(R.id.imgStatus)
        txtStatus = findViewById(R.id.txtStatus)
        txtStatusDetail = findViewById(R.id.txtStatusDetail)
        btnSetDefault = findViewById(R.id.btnSetDefault)
        cardPerms = findViewById(R.id.cardPerms)
        txtPerms = findViewById(R.id.txtPerms)
        switchEnabled = findViewById(R.id.switchEnabled)
        txtDelay = findViewById(R.id.txtDelay)
        listNumbers = findViewById(R.id.listNumbers)
        txtEmpty = findViewById(R.id.txtEmpty)
        inputNumber = findViewById(R.id.inputNumber)
        radioRoute = findViewById(R.id.radioRoute)
        txtVolume = findViewById(R.id.txtVolume)

        btnSetDefault.setOnClickListener { requestDefaultDialer() }
        findViewById<View>(R.id.btnPerms).setOnClickListener { fixPermission() }
        switchEnabled.setOnCheckedChangeListener { _, checked ->
            if (!updatingSwitch) {
                settings.enabled = checked
                refreshStatus()
            }
        }
        findViewById<View>(R.id.btnDelayMinus).setOnClickListener { changeDelay(-1) }
        findViewById<View>(R.id.btnDelayPlus).setOnClickListener { changeDelay(1) }
        findViewById<View>(R.id.btnAdd).setOnClickListener { addTypedNumber() }
        inputNumber.setOnEditorActionListener { _, actionId, event ->
            val enterKey = event != null &&
                event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_DONE || enterKey) {
                addTypedNumber()
                true
            } else {
                false
            }
        }
        findViewById<View>(R.id.btnPickContact).setOnClickListener { pickContact() }
        radioRoute.setOnCheckedChangeListener { _, checkedId ->
            if (!updatingSwitch) {
                settings.autoRoute =
                    if (checkedId == R.id.radioEarpiece) Settings.AutoRoute.EARPIECE else Settings.AutoRoute.SPEAKER
                refreshStatus()
            }
        }
        findViewById<View>(R.id.btnVolMinus).setOnClickListener { changeVolume(-1) }
        findViewById<View>(R.id.btnVolPlus).setOnClickListener { changeVolume(1) }
        findViewById<View>(R.id.btnContacts).setOnClickListener {
            startActivity(Intent(this, ContactsActivity::class.java))
        }
        findViewById<View>(R.id.btnHistory).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        findViewById<View>(R.id.btnDialer).setOnClickListener {
            startActivity(Intent(this, DialerActivity::class.java))
        }
        findViewById<View>(R.id.btnReturnToCall).setOnClickListener { CallManager.openCallScreen(this) }
        findViewById<TextView>(R.id.txtVersion).text = getString(R.string.version_fmt, appVersion())

        if (savedInstanceState == null) askNotificationsOnce()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun refreshAll() {
        refreshStatus()
        refreshPermissions()
        updatingSwitch = true
        switchEnabled.isChecked = settings.enabled
        radioRoute.check(
            if (settings.autoRoute == Settings.AutoRoute.EARPIECE) R.id.radioEarpiece else R.id.radioSpeaker,
        )
        updatingSwitch = false
        refreshDelay()
        refreshVolume()
        refreshNumbers()
        findViewById<View>(R.id.btnReturnToCall).visibility =
            if (CallManager.calls.isNotEmpty()) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------ default phone app

    private fun isDefaultDialer(): Boolean {
        val rm = roleManager ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_DIALER) && rm.isRoleHeld(RoleManager.ROLE_DIALER)
    }

    private fun refreshStatus() {
        val isDefault = isDefaultDialer()
        btnSetDefault.visibility = if (isDefault) View.GONE else View.VISIBLE
        btnSetDefault.setText(if (roleRequestFailed) R.string.open_default_apps else R.string.set_default)
        when {
            !isDefault -> showStatus(false, R.string.status_not_default, R.string.status_not_default_detail)
            !settings.enabled -> showStatus(false, R.string.status_disabled, R.string.status_disabled_detail)
            settings.numbers().isEmpty() -> showStatus(false, R.string.status_no_numbers, R.string.status_no_numbers_detail)
            settings.autoRoute == Settings.AutoRoute.EARPIECE ->
                showStatus(true, R.string.status_ready, R.string.status_ready_detail_earpiece)
            else -> showStatus(true, R.string.status_ready, R.string.status_ready_detail)
        }
    }

    private fun showStatus(ok: Boolean, title: Int, detail: Int) {
        imgStatus.setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_warning)
        imgStatus.imageTintList = ColorStateList.valueOf(getColor(if (ok) R.color.ok else R.color.warn))
        txtStatus.setText(title)
        txtStatusDetail.setText(detail)
    }

    private fun requestDefaultDialer() {
        val rm = roleManager
        if (!roleRequestFailed && rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            try {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE)
                return
            } catch (e: Exception) {
                // Fall back to the system settings screen below.
            }
        }
        openDefaultAppsSettings()
    }

    private fun openDefaultAppsSettings() {
        try {
            startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            toast(R.string.pick_in_settings)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(SystemSettings.ACTION_SETTINGS))
        }
    }

    // ------------------------------------------------------------ permissions

    private fun refreshPermissions() {
        permissionFix = when {
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                PermissionFix.NOTIFICATIONS
            Build.VERSION.SDK_INT >= 34 &&
                getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == false ->
                PermissionFix.FULL_SCREEN
            else -> PermissionFix.NONE
        }
        cardPerms.visibility = if (permissionFix == PermissionFix.NONE) View.GONE else View.VISIBLE
        when (permissionFix) {
            PermissionFix.NOTIFICATIONS -> txtPerms.setText(R.string.perm_notif)
            PermissionFix.FULL_SCREEN -> txtPerms.setText(R.string.perm_fsi)
            PermissionFix.NONE -> Unit
        }
    }

    private fun fixPermission() {
        when (permissionFix) {
            PermissionFix.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT < 33) return
                val canAsk = !askedBefore() ||
                    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                if (canAsk) {
                    markAsked()
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
                } else {
                    openNotificationSettings()
                }
            }
            PermissionFix.FULL_SCREEN -> {
                if (Build.VERSION.SDK_INT < 34) return
                try {
                    startActivity(
                        Intent(
                            SystemSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                } catch (e: ActivityNotFoundException) {
                    openNotificationSettings()
                }
            }
            PermissionFix.NONE -> Unit
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(SystemSettings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.perm_notif)
        }
    }

    private fun askNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (askedBefore()) return
        markAsked()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
    }

    private fun askedBefore() = getPreferences(MODE_PRIVATE).getBoolean(KEY_ASKED_NOTIFICATIONS, false)

    private fun markAsked() {
        getPreferences(MODE_PRIVATE).edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshAll()
    }

    // ------------------------------------------------------------ delay

    private fun changeDelay(step: Int) {
        settings.delaySec = settings.delaySec + step
        refreshDelay()
    }

    private fun refreshDelay() {
        val seconds = settings.delaySec
        txtDelay.text = if (seconds == 0) getString(R.string.delay_now) else getString(R.string.delay_value, seconds)
    }

    // ------------------------------------------------------------ call volume after an auto-answer

    private fun changeVolume(step: Int) {
        settings.autoVolumeStep = settings.autoVolumeStep + step
        refreshVolume()
    }

    private fun refreshVolume() {
        val step = settings.autoVolumeStep
        txtVolume.text = if (step == 0) {
            getString(R.string.volume_keep)
        } else {
            getString(R.string.volume_pct, step * 100 / Settings.MAX_VOLUME_STEP)
        }
    }

    // ------------------------------------------------------------ numbers

    private fun refreshNumbers() {
        val items = settings.numbers()
        listNumbers.removeAllViews()
        txtEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        val inflater = LayoutInflater.from(this)
        for (item in items) {
            val row = inflater.inflate(R.layout.item_number, listNumbers, false)
            val formatted = CallManager.formatNumber(item.number)
            row.findViewById<TextView>(R.id.itemName).text = item.name.ifBlank { formatted }
            val numberView = row.findViewById<TextView>(R.id.itemNumber)
            numberView.text = formatted
            numberView.visibility = if (item.name.isBlank()) View.GONE else View.VISIBLE
            row.findViewById<View>(R.id.itemDelete).setOnClickListener { confirmDelete(item) }
            listNumbers.addView(row)
        }
    }

    private fun confirmDelete(item: AllowedNumber) {
        val label = item.name.ifBlank { CallManager.formatNumber(item.number) }
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_msg, label))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                settings.removeNumber(item.number)
                refreshAll()
            }
            .show()
    }

    private fun addTypedNumber() {
        val typed = inputNumber.text?.toString().orEmpty()
        if (typed.isBlank()) {
            toast(R.string.type_number_first)
            return
        }
        val result = settings.addNumber(typed, "")
        showAddResult(result)
        if (result == Settings.AddResult.ADDED) {
            inputNumber.setText("")
            hideKeyboard()
        }
        refreshAll()
    }

    private fun pickContact() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI),
                REQ_PICK,
            )
        } catch (e: ActivityNotFoundException) {
            toast(R.string.no_contacts_app)
        }
    }

    private fun addFromContact(uri: Uri) {
        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            )
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val number = cursor.getString(0) ?: ""
                    val name = cursor.getString(1) ?: ""
                    showAddResult(settings.addNumber(number, name))
                }
            }
        } catch (e: Exception) {
            toast(R.string.contact_read_failed)
        }
        refreshAll()
    }

    private fun showAddResult(result: Settings.AddResult) {
        when (result) {
            Settings.AddResult.ADDED -> toast(R.string.added)
            Settings.AddResult.DUPLICATE -> toast(R.string.duplicate)
            Settings.AddResult.INVALID -> toast(R.string.invalid_number)
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(inputNumber.windowToken, 0)
        inputNumber.clearFocus()
    }

    // ------------------------------------------------------------ results

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_ROLE -> {
                if (!isDefaultDialer()) roleRequestFailed = true
                refreshAll()
            }
            REQ_PICK -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) addFromContact(uri)
            }
        }
    }

    private fun appVersion(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    companion object {
        private const val REQ_ROLE = 1
        private const val REQ_PICK = 2
        private const val REQ_NOTIFICATIONS = 3
        private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    }
}
