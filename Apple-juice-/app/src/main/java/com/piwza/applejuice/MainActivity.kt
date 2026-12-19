package com.piwza.applejuice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setContent { MaterialTheme { AppRoot() } }
    }
}

private fun requiredPermissions(): List<String> = buildList {
    add(Manifest.permission.READ_PHONE_STATE)
    add(Manifest.permission.READ_CALL_LOG)
    add(Manifest.permission.ANSWER_PHONE_CALLS)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}

private fun permLabel(p: String) = when (p) {
    Manifest.permission.READ_PHONE_STATE -> "สถานะโทรศัพท์ / SIM"
    Manifest.permission.READ_CALL_LOG -> "เลขผู้โทร (Call log)"
    Manifest.permission.ANSWER_PHONE_CALLS -> "รับสาย"
    else -> "การแจ้งเตือน"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    var tab by remember { mutableStateOf(0) }
    var tick by remember { mutableStateOf(0) } // bump to refresh from Store
    val titles = listOf("หน้าหลัก", "Whitelist", "ตั้งค่า", "ประวัติ", "สิทธิ์")
    Scaffold(
        topBar = { TopAppBar(title = { Text("Apple Juice") }) },
        bottomBar = {
            NavigationBar {
                titles.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text("${i + 1}") }, label = { Text(t, maxLines = 1) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).padding(16.dp)) {
            key(tick) {
                when (tab) {
                    0 -> Dashboard { tick++ }
                    1 -> WhitelistScreen { tick++ }
                    2 -> SettingsScreen { tick++ }
                    3 -> HistoryScreen { tick++ }
                    else -> PermissionScreen { tick++ }
                }
            }
        }
    }
}

@Composable
fun Dashboard(refresh: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val missing = requiredPermissions().filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Auto Answer", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Switch(checked = Store.enabled, onCheckedChange = { on ->
                Store.enabled = on
                val i = Intent(ctx, CallWatcherService::class.java)
                if (on) ContextCompat.startForegroundService(ctx, i) else ctx.stopService(i)
                refresh()
            })
        }
        Text(if (Store.enabled) "สถานะ: เปิดอยู่ (เฝ้า SIM 1)" else "สถานะ: ปิดอยู่")
        Text("เบอร์ใน Whitelist: ${Store.whitelist().size}")
        Text("สิทธิ์ที่จำเป็น: " + if (missing.isEmpty()) "ครบแล้ว" else "ขาด ${missing.size} รายการ (ดูแท็บ สิทธิ์)")
        Text("รุ่นแรกจัดการเฉพาะ SIM 1 / เบอร์นอก Whitelist ไม่ถูกแตะต้อง / ไม่บันทึกเสียง",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun WhitelistScreen(refresh: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var number by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val uri: Uri = r.data?.data ?: return@rememberLauncherForActivityResult
            ctx.contentResolver.query(uri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                null, null, null)?.use { c ->
                if (c.moveToFirst()) { number = c.getString(0) ?: ""; label = c.getString(1) ?: "" }
            }
        }
    }
    val list = Store.whitelist()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(number, { number = it }, label = { Text("เบอร์โทร (เช่น 0812345678 หรือ +66…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(label, { label = it }, label = { Text("ชื่อ (ไม่บังคับ)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (PhoneUtil.normalize(number).length >= 5 && list.none { PhoneUtil.same(it.number, number) }) {
                    Store.saveWhitelist(list + Entry(number.trim(), label.trim(), true))
                    number = ""; label = ""; refresh()
                }
            }) { Text("เพิ่ม") }
            OutlinedButton(onClick = {
                picker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            }) { Text("เลือกจากรายชื่อ") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(list) { e ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.number, style = MaterialTheme.typography.bodyLarge)
                        if (e.label.isNotBlank()) Text(e.label, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = e.enabled, onCheckedChange = { on ->
                        Store.saveWhitelist(list.map { if (it == e) it.copy(enabled = on) else it }); refresh()
                    })
                    TextButton(onClick = { Store.saveWhitelist(list - e); refresh() }) { Text("ลบ") }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(refresh: () -> Unit) {
    var delay by remember { mutableStateOf(Store.delaySec.toFloat()) }
    var speaker by remember { mutableStateOf(Store.speaker) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("หน่วงก่อนรับสาย: ${delay.toInt()} วินาที")
        Slider(value = delay, onValueChange = { delay = it; Store.delaySec = it.toInt() }, valueRange = 0f..30f, steps = 29)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("เปิด Speakerphone หลังรับสาย", Modifier.weight(1f))
            Switch(checked = speaker, onCheckedChange = { speaker = it; Store.speaker = it })
        }
        Text("SIM ที่จัดการ: SIM 1 (รุ่นแรกล็อกไว้)")
        Text("ถ้าเครื่องปิดแอปเบื้องหลัง ให้ตั้งแอปนี้เป็น \"ไม่จำกัดแบตเตอรี่\" ในตั้งค่าเครื่อง",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun HistoryScreen(refresh: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("d MMM yyyy HH:mm:ss", Locale("th", "TH")) }
    val all = Store.history().filter { q.isBlank() || it.number.contains(q) || it.status.contains(q) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, label = { Text("ค้นหา") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(onClick = { Store.clearHistory(); refresh() }) { Text("ลบทั้งหมด") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(all) { h ->
                Column {
                    Text(h.number, style = MaterialTheme.typography.bodyLarge)
                    Text("${fmt.format(Date(h.time))} • SIM ${h.sim} • ${h.status}" +
                        if (h.durationSec > 0) " • ${h.durationSec} วิ" else "",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(refresh: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perms = requiredPermissions()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        perms.forEach { p ->
            val ok = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
            Text((if (ok) "✅ " else "❌ ") + permLabel(p))
        }
        Button(onClick = { launcher.launch(perms.toTypedArray()) }) { Text("ขอสิทธิ์ทั้งหมด") }
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }) { Text("เปิดหน้าตั้งค่าแอป") }
    }
}
