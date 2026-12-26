package com.piwza.applejuice.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import com.piwza.applejuice.AJLog
import com.piwza.applejuice.PhoneNumbers
import com.piwza.applejuice.R
import com.piwza.applejuice.Settings
import com.piwza.applejuice.call.CallManager

/** Recent calls. Tap = dial pad with the number, phone button = call back, long press = add to the auto-answer list. */
class HistoryActivity : Activity() {

    private data class Entry(
        val number: String,
        val name: String,
        val type: Int,
        val date: Long,
        val duration: Long,
    ) {
        val hasNumber: Boolean get() = PhoneNumbers.normalize(number).length >= 3
    }

    private val entries = ArrayList<Entry>()
    private val nameCache = HashMap<String, String>()
    private val adapter = EntryAdapter()
    private lateinit var txtEmpty: TextView
    private var askedPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        txtEmpty = findViewById(R.id.txtHistoryEmpty)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        val list = findViewById<ListView>(R.id.listHistory)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> entries.getOrNull(position)?.let { openDialPad(it) } }
        list.setOnItemLongClickListener { _, _, position, _ ->
            entries.getOrNull(position)?.let { offerToAdd(it) }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            entries.clear()
            adapter.notifyDataSetChanged()
            showEmpty(R.string.history_need_permission)
            if (!askedPermission) {
                askedPermission = true
                requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CONTACTS), REQ_CALL_LOG)
            }
            return
        }
        entries.clear()
        nameCache.clear()
        try {
            val projection = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
            )
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && entries.size < MAX_ROWS) {
                    val number = cursor.getString(0) ?: ""
                    // Look the name up now, so a number saved a moment ago shows its name at once.
                    val saved = savedName(number)
                    entries.add(
                        Entry(
                            number = number,
                            name = saved ?: cursor.getString(1) ?: "",
                            type = cursor.getInt(2),
                            date = cursor.getLong(3),
                            duration = cursor.getLong(4),
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            AJLog.w("AJ_HISTORY_FAIL", e)
        }
        AJLog.i("AJ_HISTORY rows=${entries.size}")
        adapter.notifyDataSetChanged()
        if (entries.isEmpty()) showEmpty(R.string.history_empty) else txtEmpty.visibility = View.GONE
    }

    /** Name of the saved contact with this number, "" if none, null if contacts can't be read. */
    private fun savedName(number: String): String? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val key = PhoneNumbers.normalize(number)
        if (key.length < 3) return null
        nameCache[key]?.let { return it }
        val name = try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else "" } ?: ""
        } catch (e: Exception) {
            ""
        }
        nameCache[key] = name
        return name
    }

    private fun showEmpty(text: Int) {
        txtEmpty.setText(text)
        txtEmpty.visibility = View.VISIBLE
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_LOG) load()
    }

    // ------------------------------------------------------------ actions

    private fun openDialPad(entry: Entry) {
        if (!entry.hasNumber) return
        startActivity(
            Intent(this, DialerActivity::class.java)
                .setAction(Intent.ACTION_DIAL)
                .setData(Uri.fromParts("tel", entry.number, null)),
        )
    }

    private fun callBack(entry: Entry) {
        if (!entry.hasNumber) return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            openDialPad(entry)
            return
        }
        try {
            // No SIM given: Telecom uses the default SIM, or the call screen asks which one.
            getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", entry.number, null), Bundle())
        } catch (e: Exception) {
            AJLog.w("AJ_HISTORY_CALL_FAIL", e)
            openDialPad(entry)
        }
    }

    private fun offerToAdd(entry: Entry) {
        if (!entry.hasNumber) return
        val label = labelOf(entry)
        AlertDialog.Builder(this)
            .setTitle(R.string.history_add_title)
            .setMessage(getString(R.string.history_add_msg, label))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.add) { _, _ ->
                when (Settings.get(this).addNumber(entry.number, entry.name)) {
                    Settings.AddResult.ADDED -> toast(R.string.added)
                    Settings.AddResult.DUPLICATE -> toast(R.string.duplicate)
                    Settings.AddResult.INVALID -> toast(R.string.invalid_number)
                }
            }
            .show()
    }

    // ------------------------------------------------------------ list rows

    private fun labelOf(entry: Entry): String = when {
        entry.name.isNotBlank() -> entry.name
        entry.hasNumber -> CallManager.formatNumber(entry.number)
        else -> getString(R.string.unknown_number)
    }

    private fun typeLabel(type: Int): Int = when (type) {
        CallLog.Calls.OUTGOING_TYPE -> R.string.history_outgoing
        CallLog.Calls.MISSED_TYPE -> R.string.history_missed
        CallLog.Calls.REJECTED_TYPE -> R.string.history_rejected
        CallLog.Calls.BLOCKED_TYPE -> R.string.history_blocked
        else -> R.string.history_incoming
    }

    private fun typeIcon(type: Int): Int = when (type) {
        CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_call_made
        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> R.drawable.ic_call_missed
        CallLog.Calls.BLOCKED_TYPE -> R.drawable.ic_block
        else -> R.drawable.ic_call_received
    }

    private fun whenText(entry: Entry): String {
        val flags = if (DateUtils.isToday(entry.date)) {
            DateUtils.FORMAT_SHOW_TIME
        } else {
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
        }
        return DateUtils.formatDateTime(this, entry.date, flags)
    }

    private inner class EntryAdapter : BaseAdapter() {
        override fun getCount(): Int = entries.size

        override fun getItem(position: Int): Any = entries[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView ?: layoutInflater.inflate(R.layout.item_history, parent, false)
            val entry = entries[position]
            val missed = entry.type == CallLog.Calls.MISSED_TYPE
            val tint = getColor(if (missed) R.color.red else R.color.text2)

            row.findViewById<ImageView>(R.id.historyIcon).apply {
                setImageResource(typeIcon(entry.type))
                imageTintList = ColorStateList.valueOf(tint)
            }
            row.findViewById<TextView>(R.id.historyName).apply {
                text = labelOf(entry)
                setTextColor(getColor(if (missed) R.color.red else R.color.text))
            }
            val parts = arrayListOf(getString(typeLabel(entry.type)), whenText(entry))
            if (entry.duration > 0) parts.add(DateUtils.formatElapsedTime(entry.duration))
            row.findViewById<TextView>(R.id.historyDetail).text = parts.joinToString(" · ")
            row.findViewById<View>(R.id.historySave).apply {
                visibility = if (entry.hasNumber && entry.name.isBlank()) View.VISIBLE else View.GONE
                setOnClickListener { ContactActions.addContact(this@HistoryActivity, entry.number) }
            }
            row.findViewById<View>(R.id.historyCall).apply {
                visibility = if (entry.hasNumber) View.VISIBLE else View.INVISIBLE
                setOnClickListener { callBack(entry) }
            }
            return row
        }
    }

    companion object {
        private const val REQ_CALL_LOG = 1
        private const val MAX_ROWS = 300
    }
}
