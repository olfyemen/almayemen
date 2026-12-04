package com.alma.toolbox.screentime

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alma.toolbox.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Sleep mode + per-app rules and timers, shown inside «وقت الاستخدام». */
@Composable
fun RulesSection(version: Int, onChange: () -> Unit) {
    val ctx = LocalContext.current
    val d = remember(version) { AppRules.load(ctx) }
    var edit by remember { mutableStateOf<AppRule?>(null) }
    var pick by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(d) { while (d.rules.any { it.timerEnd > System.currentTimeMillis() } || AppRules.modeOn(d)) { delay(1000); tick++ } }

    val vpn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        onChange(); ScreenTime.check(ctx)
    }
    var modeMin by remember { mutableIntStateOf(60) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard(title = "⚡ أوضاع سريعة") {
            key(tick) {
                if (AppRules.modeOn(d)) {
                    Text("${AppRules.modeName(d.mode)} يعمل · باقي ${ScreenTime.clock(d.modeEnd - System.currentTimeMillis())}", fontWeight = FontWeight.Bold, color = Good)
                    OutlinedButton(onClick = { AppRules.endMode(ctx); onChange() }, modifier = Modifier.fillMaxWidth()) { Text("إنهاء الوضع الآن") }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 60, 90, 120, 180).forEach { m -> FilterChip(modeMin == m, { modeMin = m }, label = { Text(ScreenTime.fmt(m * 60_000L)) }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (ScreenTime.distracting(ctx).isEmpty()) android.widget.Toast.makeText(ctx, "اختر التطبيقات المشتتة أولاً من قسم البومودورو في الأسفل", android.widget.Toast.LENGTH_LONG).show()
                            else { AppRules.startMode(ctx, "focus", modeMin); onChange() }
                        }, modifier = Modifier.weight(1f)) { Text("🎯 تركيز") }
                        Button(onClick = { AppRules.startMode(ctx, "family", modeMin); onChange() }, modifier = Modifier.weight(1f)) { Text("👨‍👩‍👧 وقت العائلة") }
                    }
                    Text("التركيز يقفل التطبيقات المشتتة. وقت العائلة يقفل كل شيء ما عدا الهاتف والواتساب والمستثناة.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { if (!com.alma.toolbox.Shortcuts.pinMode(ctx, "focus", modeMin)) noPin(ctx) }) { Text("📌 اختصار التركيز") }
                        TextButton(onClick = { if (!com.alma.toolbox.Shortcuts.pinMode(ctx, "family", modeMin)) noPin(ctx) }) { Text("📌 اختصار العائلة") }
                    }
                }
            }
        }
        SectionCard(title = "🌙 وضع النوم") {
            SwitchRow("قفل التطبيقات في وقت النوم", d.sleepOn, "الهاتف والواتساب والمستثناة تبقى تعمل") { v -> AppRules.save(ctx, d.copy(sleepOn = v)); onChange() }
            if (d.sleepOn) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { pickTime(ctx, d.sleepFrom) { AppRules.save(ctx, d.copy(sleepFrom = it)); onChange() } }, label = { Text("من ${AppRules.fmtMin(d.sleepFrom)}") })
                AssistChip(onClick = { pickTime(ctx, d.sleepTo) { AppRules.save(ctx, d.copy(sleepTo = it)); onChange() } }, label = { Text("إلى ${AppRules.fmtMin(d.sleepTo)}") })
            }
        }
        SectionCard(title = "📱 حدود التطبيقات والمؤقتات") {
            Text("لكل تطبيق: حد يومي، أو أوقات مسموحة، أو مؤقت تنازلي. عند الانتهاء يُغلق التطبيق.", style = MaterialTheme.typography.bodySmall)
            key(tick) {
                d.rules.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { edit = r }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontWeight = FontWeight.SemiBold)
                            Text(AppRules.describe(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                        if (r.timerEnd > 0) TextButton(onClick = { AppRules.stopTimer(ctx, r.pkg); onChange() }) { Text("إلغاء المؤقت") }
                    }
                }
            }
            Button(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) { Text("+ قاعدة أو مؤقت لتطبيق") }
            SwitchRow("📊 تقرير أسبوعي يوم الجمعة", d.weekly, "مجموع الأسبوع ومقارنته بالأسبوع الماضي") { v -> AppRules.save(ctx, d.copy(weekly = v)); onChange() }
        }
        SectionCard(title = "🔇 عند إغلاق تطبيق بقاعدة") {
            SwitchRow("إيقاف صوته", d.muteOnClose, "توقف موسيقى يوتيوب والمشغلات عند انتهاء الوقت") { v -> AppRules.save(ctx, d.copy(muteOnClose = v)); onChange() }
            SwitchRow("قطع النت عنه", d.netOnClose, "يتوقف أي بث أو تحميل في الخلفية حتى تنتهي القاعدة") { v -> AppRules.save(ctx, d.copy(netOnClose = v)); onChange() }
            if (d.netOnClose && !com.alma.toolbox.data.DataGuard.vpnReady(ctx)) {
                Text("قطع النت يحتاج موافقة VPN مرة واحدة (نفس طريقة «عداد النت»).", style = MaterialTheme.typography.bodySmall, color = Warn)
                Button(onClick = { android.net.VpnService.prepare(ctx)?.let { vpn.launch(it) } }) { Text("منح الموافقة") }
            }
        }
    }
    if (pick) SingleAppPicker(onDismiss = { pick = false }) { pkg, name -> pick = false; edit = d.rules.firstOrNull { it.pkg == pkg } ?: AppRule(pkg, name) }
    edit?.let { r -> RuleDialog(r, onDismiss = { edit = null }, onDelete = { AppRules.remove(ctx, r.pkg); edit = null; onChange() }) { n, timer ->
        AppRules.upsert(ctx, n)
        if (timer > 0) {
            AppRules.startTimer(ctx, n.pkg, n.name, timer)
            ctx.packageManager.getLaunchIntentForPackage(n.pkg)?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        edit = null; onChange()
    } }
}

private fun noPin(ctx: android.content.Context) =
    android.widget.Toast.makeText(ctx, "الشاشة الرئيسية (اللانشر) لا تدعم إضافة الاختصارات", android.widget.Toast.LENGTH_LONG).show()

@Composable
private fun RuleDialog(r: AppRule, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (AppRule, Int) -> Unit) {
    val ctx = LocalContext.current
    var limit by remember { mutableIntStateOf(r.limitMin) }
    var window by remember { mutableStateOf(r.fromMin >= 0) }
    var from by remember { mutableIntStateOf(if (r.fromMin >= 0) r.fromMin else 16 * 60) }
    var to by remember { mutableIntStateOf(if (r.toMin >= 0) r.toMin else 18 * 60) }
    var timer by remember { mutableIntStateOf(0) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(r.name) }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScrollCompat(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("⏱ حد يومي", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 15, 30, 60, 90, 120, 180).forEach { m -> FilterChip(limit == m, { limit = m }, label = { Text(if (m == 0) "بلا حد" else ScreenTime.fmt(m * 60_000L)) }) }
            }
            Text("🕘 أوقات مسموحة فقط", fontWeight = FontWeight.Bold)
            SwitchRow("يعمل فقط بين ساعتين", window) { window = it }
            if (window) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { pickTime(ctx, from) { from = it } }, label = { Text("من ${AppRules.fmtMin(from)}") })
                AssistChip(onClick = { pickTime(ctx, to) { to = it } }, label = { Text("إلى ${AppRules.fmtMin(to)}") })
            }
            Text("⏳ مؤقت تنازلي الآن", fontWeight = FontWeight.Bold)
            Text("يفتح التطبيق، وبعد المدة يُغلق ويبقى مغلقاً بقية اليوم.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 10, 15, 30, 45, 60, 90, 120).forEach { m -> FilterChip(timer == m, { timer = m }, label = { Text(if (m == 0) "بدون" else ScreenTime.fmt(m * 60_000L)) }) }
            }
            if (r.limitMin > 0 || r.fromMin >= 0 || r.timerEnd > 0) TextButton(onClick = onDelete) { Text("حذف كل قواعد هذا التطبيق", color = Bad) }
        }
    }, confirmButton = {
        Button(onClick = { onSave(r.copy(limitMin = limit, fromMin = if (window) from else -1, toMin = if (window) to else -1), timer) }) {
            Text(if (timer > 0) "حفظ وابدأ المؤقت" else "حفظ")
        }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}

@Composable
private fun Modifier.verticalScrollCompat() = this.then(Modifier.verticalScroll(rememberScrollState()))

@Composable
fun SingleAppPicker(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val apps by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
                .filter { it.first !in ScreenTime.systemAllowed(ctx) }.sortedBy { it.second }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("اختر التطبيق") }, text = {
        Column {
            OutlinedTextField(q, { q = it }, placeholder = { Text("بحث") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(apps.filter { q.isBlank() || it.second.contains(q.trim(), true) }, key = { it.first }) { (p, n) ->
                    Text(n, Modifier.fillMaxWidth().clickable { onPick(p, n) }.padding(vertical = 12.dp))
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } })
}
