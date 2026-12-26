package com.piwza.applejuice.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.PhoneNumbers
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.call.CallManager
import java.util.Locale

/** The phone's contacts: search, call, edit, save a new one, or put one on the auto-answer list. */
class ContactsActivity : Activity() {

    private data class Contact(val id: Long, val lookup: String, val name: String, val number: String) {
        val key: String = PhoneNumbers.normalize(number)
        val lowerName: String = name.lowercase(Locale.ROOT)
    }

    private val all = ArrayList<Contact>()
    private val shown = ArrayList<Contact>()
    private var listedKeys: Set<String> = emptySet()
    private val adapter = ContactAdapter()
    private lateinit var txtEmpty: TextView
    private lateinit var inputSearch: EditText
    private var askedPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_contacts)
        txtEmpty = findViewById(R.id.txtContactsEmpty)
        inputSearch = findViewById(R.id.inputSearch)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnAddContact).setOnClickListener {
            // If the search box holds a number, start the new contact with it.
            val typed = inputSearch.text.toString()
            ContactActions.addContact(this, if (looksLikeNumber(typed)) typed.trim() else null)
        }
        inputSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filter()
        })
        val list = findViewById<ListView>(R.id.listContacts)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> shown.getOrNull(position)?.let { showActions(it) } }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        all.clear()
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            filter()
            if (!askedPermission) {
                askedPermission = true
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_CONTACTS)
            }
            return
        }
        val seen = HashSet<String>()
        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() && all.size < MAX_ROWS) {
                    val number = cursor.getString(3) ?: continue
                    val contact = Contact(
                        id = cursor.getLong(0),
                        lookup = cursor.getString(1) ?: "",
                        name = cursor.getString(2) ?: "",
                        number = number,
                    )
                    // The same number saved twice in one contact (e.g. phone + Google account) shows once.
                    if (contact.key.isEmpty() || !seen.add("${contact.id}|${contact.key}")) continue
                    all.add(contact)
                }
            }
        } catch (e: Exception) {
            AJLog.w("AJ_CONTACTS_FAIL", e)
        }
        listedKeys = Settings.get(this).numbers().map { PhoneNumbers.normalize(it.number) }.toSet()
        AJLog.i("AJ_CONTACTS rows=${all.size}")
        filter()
    }

    private fun filter() {
        val query = inputSearch.text.toString().trim()
        shown.clear()
        if (query.isEmpty()) {
            shown.addAll(all)
        } else {
            val lower = query.lowercase(Locale.ROOT)
            val digits = PhoneNumbers.normalize(query)
            for (c in all) {
                val byName = c.lowerName.contains(lower)
                val byNumber = looksLikeNumber(query) && digits.isNotEmpty() && c.key.contains(digits)
                if (byName || byNumber) shown.add(c)
            }
            AJLog.i("AJ_CONTACTS_FILTER q=${query.length}chars shown=${shown.size}")
        }
        adapter.notifyDataSetChanged()
        val emptyText = when {
            checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED ->
                R.string.contacts_need_permission
            all.isEmpty() -> R.string.contacts_empty
            shown.isEmpty() -> R.string.contacts_no_match
            else -> 0
        }
        if (emptyText == 0) {
            txtEmpty.visibility = View.GONE
        } else {
            txtEmpty.setText(emptyText)
            txtEmpty.visibility = View.VISIBLE
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CONTACTS) load()
    }

    // ------------------------------------------------------------ actions

    private fun showActions(contact: Contact) {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add(getString(R.string.call)); actions.add { ContactActions.call(this, contact.number) }
        labels.add(getString(R.string.open_dialer)); actions.add { ContactActions.openDialPad(this, contact.number) }
        labels.add(getString(R.string.contact_edit)); actions.add { ContactActions.editContact(this, contact.id, contact.lookup) }
        if (contact.key !in listedKeys) {
            labels.add(getString(R.string.contact_add_auto))
            actions.add {
                ContactActions.addToAutoList(this, contact.number, contact.name)
                listedKeys = Settings.get(this).numbers().map { PhoneNumbers.normalize(it.number) }.toSet()
                adapter.notifyDataSetChanged()
            }
        }
        AlertDialog.Builder(this)
            .setTitle(contact.name.ifBlank { CallManager.formatNumber(contact.number) })
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun looksLikeNumber(text: String): Boolean {
        val t = text.trim()
        return t.isNotEmpty() && t.all { Character.digit(it, 10) >= 0 || it in "+-() " }
    }

    // ------------------------------------------------------------ rows

    private inner class ContactAdapter : BaseAdapter() {
        override fun getCount(): Int = shown.size

        override fun getItem(position: Int): Any = shown[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView ?: layoutInflater.inflate(R.layout.item_contact, parent, false)
            val c = shown[position]
            val title = c.name.ifBlank { CallManager.formatNumber(c.number) }
            row.findViewById<TextView>(R.id.contactInitial).text =
                title.firstOrNull { it.isLetterOrDigit() && it !in "เแโใไ" }?.uppercaseChar()?.toString() ?: "#"
            row.findViewById<TextView>(R.id.contactName).text = title
            row.findViewById<TextView>(R.id.contactNumber).text = CallManager.formatNumber(c.number)
            row.findViewById<View>(R.id.contactBadge).visibility = if (c.key in listedKeys) View.VISIBLE else View.GONE
            row.findViewById<View>(R.id.contactCall).setOnClickListener { ContactActions.call(this@ContactsActivity, c.number) }
            return row
        }
    }

    companion object {
        private const val REQ_CONTACTS = 1
        private const val MAX_ROWS = 5000
    }
}
