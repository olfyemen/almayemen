package com.alma.toolbox.applock

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.alma.toolbox.ledger.askBiometric
import com.alma.toolbox.ledger.bioAvailable
import com.alma.toolbox.screentime.ScreenTime
import com.alma.toolbox.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppLockScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    // the settings themselves are behind the PIN, or anyone could switch the lock off
    var open by remember { mutableStateOf(AppLock.pinHash(ctx).isEmpty()) }
    var setPin by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    ToolScaffold("🔒 قفل التطبيقات", onBack) { pad ->
        if (!open) {
            GateCard(Modifier.padding(pad)) { open = true }
            return@ToolScaffold
        }
        val on = remember(version) { AppLock.enabled(ctx) }
        val locked = remember(version) { AppLock.apps(ctx) }
        val usage = remember(version) { ScreenTime.hasUsage(ctx) }
        val overlay = remember(version) { ScreenTime.hasOverlay(ctx) }
        var q by remember { mutableStateOf("") }
        val apps by produceState(emptyList<Pair<String, String>>()) {
            value = withContext(Dispatchers.IO) {
                val pm = ctx.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
                    .filter { it.first != ctx.packageName }.sortedBy { it.second }
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!usage) item { Banner("لمعرفة التطبيق المفتوح امنح «الوصول إلى بيانات الاستخدام».", "فتح الإعدادات") { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
            if (!overlay) item { Banner("لإظهار شاشة القفل فوق التطبيقات امنح «الظهور فوق التطبيقات».", "منح") {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) } }
            item {
                SectionCard {
                    Text(if (on) "🟢 القفل مفعّل على ${locked.size} تطبيق" else "⚪ القفل متوقف", fontWeight = FontWeight.Bold)
                    if (AppLock.pinHash(ctx).isEmpty()) Button(onClick = { setPin = true }, modifier = Modifier.fillMaxWidth()) { Text("إنشاء رمز القفل") }
                    else {
                        SwitchRow("تفعيل قفل التطبيقات", on) { AppLock.setEnabled(ctx, it); version++ }
                        if (bioAvailable(ctx)) SwitchRow("الفتح بالبصمة", AppLock.bio(ctx)) { AppLock.setBio(ctx, it); version++ }
                        Text("متى يعود القفل؟", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(AppLock.relock(ctx) == AppLock.LEAVE, { AppLock.setRelock(ctx, AppLock.LEAVE); version++ }, label = { Text("عند الخروج من التطبيق") })
                            FilterChip(AppLock.relock(ctx) == AppLock.SCREEN, { AppLock.setRelock(ctx, AppLock.SCREEN); version++ }, label = { Text("عند إطفاء الشاشة") })
                        }
                        TextButton(onClick = { setPin = true }) { Text("تغيير الرمز") }
                    }
                    Text("💡 اقفل «الإعدادات» أيضاً حتى لا يستطيع غيرك إلغاء الأذونات. وإن نسيت الرمز تفتح بالبصمة.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            item { OutlinedTextField(q, { q = it }, placeholder = { Text("بحث عن تطبيق") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            val shown = apps.filter { q.isBlank() || it.second.contains(q.trim(), true) }.sortedByDescending { it.first in locked }
            items(shown, key = { it.first }) { (p, n) ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((if (p in locked) "🔒 " else "") + n, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Switch(p in locked, { v -> AppLock.setApp(ctx, p, v); version++ })
                    }
                }
            }
        }
    }
    if (setPin) PinDialog(hasOld = AppLock.pinHash(ctx).isNotEmpty(), onDismiss = { setPin = false }) { AppLock.setPin(ctx, it); if (!AppLock.enabled(ctx)) AppLock.setEnabled(ctx, true); setPin = false; version++ }
}

@Composable
private fun GateCard(modifier: Modifier, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (bioAvailable(ctx)) askBiometric(ctx, "إعدادات قفل التطبيقات") { onOpen() } }
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("أدخل رمز القفل لفتح الإعدادات", fontWeight = FontWeight.Bold)
        OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8); err = false; if (AppLock.check(ctx, pin)) onOpen() },
            singleLine = true, isError = err, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword))
        if (bioAvailable(ctx)) OutlinedButton(onClick = { askBiometric(ctx, "إعدادات قفل التطبيقات") { onOpen() } }) { Text("👆 بالبصمة (وإن نسيت الرمز)") }
    }
}

@Composable
private fun PinDialog(hasOld: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val num = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword)
    val pw = androidx.compose.ui.text.input.PasswordVisualTransformation()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (hasOld) "تغيير رمز القفل" else "رمز قفل التطبيقات") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(p1, { p1 = it.filter(Char::isDigit).take(8) }, label = { Text("رمز جديد (4–8 أرقام)") }, singleLine = true, keyboardOptions = num, visualTransformation = pw)
            OutlinedTextField(p2, { p2 = it.filter(Char::isDigit).take(8) }, label = { Text("تأكيد الرمز") }, singleLine = true, keyboardOptions = num, visualTransformation = pw)
            if (msg.isNotEmpty()) Text(msg, color = Bad)
        }
    }, confirmButton = {
        Button(onClick = { when { p1.length < 4 -> msg = "الرمز 4 أرقام على الأقل"; p1 != p2 -> msg = "الرمزان غير متطابقين"; else -> onSave(p1) } }) { Text("حفظ") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}
