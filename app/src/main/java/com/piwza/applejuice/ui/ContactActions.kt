package com.piwza.applejuice.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.PhoneNumbers
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.call.CallManager

/** Things the contacts list, the dial pad and the call history all do with a number. */
object ContactActions {

    /** Opens the phone's own "new contact" screen with the number filled in. */
    fun addContact(activity: Activity, number: String?): Boolean {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION)
            .setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(EXTRA_FINISH_ON_SAVE, true)
        if (!number.isNullOrBlank()) intent.putExtra(ContactsContract.Intents.Insert.PHONE, number)
        return start(activity, intent, "AJ_SAVE_CONTACT key=${PhoneNumbers.normalize(number)}")
    }

    /** Opens the phone's own editor for an existing contact. */
    fun editContact(activity: Activity, contactId: Long, lookupKey: String): Boolean {
        val uri = ContactsContract.Contacts.getLookupUri(contactId, lookupKey)
        val intent = Intent(Intent.ACTION_EDIT)
            .setDataAndType(uri, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(EXTRA_FINISH_ON_SAVE, true)
        return start(activity, intent, "AJ_EDIT_CONTACT id=$contactId")
    }

    private fun start(activity: Activity, intent: Intent, logLine: String): Boolean {
        return try {
            activity.startActivity(intent)
            AJLog.i("$logLine ok=true")
            true
        } catch (e: ActivityNotFoundException) {
            AJLog.i("$logLine ok=false")
            activity.toast(R.string.no_contacts_app)
            false
        } catch (e: Exception) {
            AJLog.w("$logLine ok=false", e)
            activity.toast(R.string.no_contacts_app)
            false
        }
    }

    /** Adds a number to the auto-answer list and says how it went. */
    fun addToAutoList(activity: Activity, number: String, name: String) {
        when (Settings.get(activity).addNumber(number, name)) {
            Settings.AddResult.ADDED -> activity.toast(R.string.added)
            Settings.AddResult.DUPLICATE -> activity.toast(R.string.duplicate)
            Settings.AddResult.INVALID -> activity.toast(R.string.invalid_number)
        }
    }

    fun isInAutoList(activity: Activity, number: String): Boolean =
        Settings.get(activity).numbers().any { PhoneNumbers.matches(it.number, number) }

    /** Calls a number. With two SIMs the person picks which one; without permission the dial pad opens instead. */
    fun call(activity: Activity, number: String) {
        if (PhoneNumbers.normalize(number).isEmpty()) return
        if (activity.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            openDialPad(activity, number)
            return
        }
        val accounts = callAccounts(activity)
        if (accounts.size < 2) {
            place(activity, number, null)
            return
        }
        val shownAccounts = accounts.take(2)
        val labels = shownAccounts.mapIndexed { i, h -> CallManager.accountLabel(activity, h, i) }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle(R.string.choose_sim)
            .setItems(labels) { _, which -> place(activity, number, shownAccounts[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun openDialPad(activity: Activity, number: String) {
        activity.startActivity(
            Intent(activity, DialerActivity::class.java)
                .setAction(Intent.ACTION_DIAL)
                .setData(Uri.fromParts("tel", number, null)),
        )
    }

    private fun callAccounts(activity: Activity): List<PhoneAccountHandle> {
        if (activity.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        return try {
            activity.getSystemService(TelecomManager::class.java)?.callCapablePhoneAccounts ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private fun place(activity: Activity, number: String, handle: PhoneAccountHandle?) {
        try {
            val extras = Bundle()
            if (handle != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            activity.getSystemService(TelecomManager::class.java)
                ?.placeCall(Uri.fromParts("tel", number, null), extras)
            AJLog.i("AJ_CONTACT_CALL key=${PhoneNumbers.normalize(number)} sim=${if (handle == null) "default" else "chosen"}")
        } catch (e: Exception) {
            AJLog.w("AJ_CONTACT_CALL_FAIL", e)
            openDialPad(activity, number)
        }
    }

    // Asks the contacts app to close itself after saving, so the person lands back here.
    private const val EXTRA_FINISH_ON_SAVE = "finishActivityOnSaveCompleted"
}
