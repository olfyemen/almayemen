package com.alma.toolbox.solar

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alma.toolbox.core.newId
import com.alma.toolbox.ui.*

@Composable
fun SolarScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var article by remember { mutableStateOf<Article?>(null) }
    BackHandler(article != null) { article = null }
    val a = article
    ToolScaffold(if (a != null) a.emoji + " " + a.title else "☀️ الطاقة الشمسية", if (a != null) ({ article = null }) else onBack) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (a != null) { ArticleView(a); return@Column }
            TabRow(tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("🧮 الحاسبة") })
                Tab(tab == 1, { tab = 1 }, text = { Text("📚 تعلّم") })
            }
            if (tab == 0) Calculator() else Learn { article = it }
        }
    }
}

// ===================== calculator =====================
@Composable
internal fun Calculator() {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf(SolarCalc.load(ctx)) }
    fun set(n: SolarData) { d = n; SolarCalc.save(ctx, n) }
    var edit by remember { mutableStateOf<Appliance?>(null) }
    val r = remember(d) { SolarCalc.compute(d) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionCard(title = "١. أجهزتك") {
                if (d.items.isEmpty()) Text("أضف الأجهزة التي تريد تشغيلها بالطاقة الشمسية.", style = MaterialTheme.typography.bodySmall)
                d.items.forEach { it ->
                    Row(Modifier.fillMaxWidth().clickable { edit = it }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((if (it.motor) "⚙ " else "") + it.name + if (it.count > 1) " ×${it.count}" else "", fontWeight = FontWeight.SemiBold)
                            Text("${it.watts}W · نهار ${SolarCalc.fmtH(it.dayHours)} س · ليل ${SolarCalc.fmtH(it.nightHours)} س",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                        Text(SolarCalc.wh(it.watts * it.count * (it.dayHours + it.nightHours)), fontWeight = FontWeight.Bold)
                    }
                }
                Button(onClick = { edit = Appliance(0, "", 0) }, modifier = Modifier.fillMaxWidth()) { Text("+ إضافة جهاز") }
            }
        }
        item {
            SectionCard(title = "٢. الإعدادات") {
                ChipRow("ساعات الذروة", listOf(4.5, 5.0, 5.5, 6.0, 6.5), d.sunHours, { SolarCalc.fmtH(it) }) { set(d.copy(sunHours = it)) }
                ChipRow("نوع البطارية", listOf("lithium", "lead"), d.battery, { if (it == "lead") "رصاص / جل" else "ليثيوم" }) { set(d.copy(battery = it)) }
                ChipRow("جهد البطارية الواحدة", listOf(12, 24, 48), d.batteryV, { "${it}V" }) { set(d.copy(batteryV = it)) }
                ChipRow("سعة البطارية الواحدة", listOf(100, 150, 200, 250, 280), d.batteryAh, { "${it}Ah" }) { set(d.copy(batteryAh = it)) }
                ChipRow("قدرة اللوح", listOf(300, 400, 450, 550, 600, 650), d.panelW, { "${it}W" }) { set(d.copy(panelW = it)) }
                ChipRow("أيام بلا شمس", listOf(1.0, 1.5, 2.0), d.autonomy, { if (it == 1.0) "ليلة واحدة" else SolarCalc.fmtH(it) + " يوم" }) { set(d.copy(autonomy = it)) }
                ChipRow("جهد النظام", listOf(0, 12, 24, 48), d.systemV, { if (it == 0) "تلقائي" else "${it}V" }) { set(d.copy(systemV = it)) }
            }
        }
        if (d.items.isNotEmpty()) item {
            SectionCard(title = "٣. النتيجة") {
                ResultRow("⚡", "الاستهلاك اليومي", SolarCalc.wh(r.totalWh), "نهاراً ${SolarCalc.wh(r.dayWh)} · ليلاً ${SolarCalc.wh(r.nightWh)}")
                ResultRow("🔝", "أقصى حمل معاً", "${r.peakW} W", "مع بدء أكبر محرك ≈ ${r.surgeW} W")
                ResultRow("∿", "الإنفرتر", "${SolarCalc.kw(r.inverterW)} موجة نقية", "جهد النظام ${r.systemV} فولت")
                ResultRow("▦", "الألواح", "${r.panels} × ${d.panelW}W", "المجموع ${SolarCalc.kw(r.panels * d.panelW)} · إنتاج متوقع ≈ ${SolarCalc.wh(r.dailyProductionWh)} يومياً")
                if (r.batParallel > 0) ResultRow("🔋", "البطاريات", "${r.batSeries * r.batParallel} × ${d.batteryV}V ${d.batteryAh}Ah",
                    "${r.batSeries} على التوالي × ${r.batParallel} على التوازي · السعة المطلوبة ≈ ${SolarCalc.wh(r.batteryWh)}")
                else ResultRow("🔋", "البطاريات", "لا تحتاج", "لا يوجد استهلاك ليلي")
                if (r.controllerA > 0) ResultRow("⚙", "المنظم", "MPPT ${r.controllerA}A", "أو إنفرتر هجين فيه منظم بهذا التيار")
                r.notes.forEach { Text("💡 $it", style = MaterialTheme.typography.bodySmall) }
                Text("تقدير تقريبي للتخطيط؛ راجع فنياً قبل الشراء.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SolarCalc.shareText(d, r)), "مشاركة الحساب"))
                }, modifier = Modifier.fillMaxWidth()) { Text("مشاركة النتيجة") }
            }
        }
    }
    edit?.let { a ->
        ApplianceDialog(a, onDismiss = { edit = null },
            onDelete = if (a.id != 0L) ({ set(d.copy(items = d.items.filter { it.id != a.id })); edit = null }) else null) { n ->
            set(d.copy(items = if (a.id == 0L) d.items + n.copy(id = newId()) else d.items.map { if (it.id == a.id) n else it })); edit = null
        }
    }
}

@Composable
private fun <T> ChipRow(label: String, options: List<T>, value: T, show: (T) -> String, onPick: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> FilterChip(o == value, { onPick(o) }, label = { Text(show(o)) }) }
    }
}

@Composable
private fun ResultRow(emoji: String, title: String, value: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 24.sp, modifier = Modifier.width(40.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
            Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ApplianceDialog(a: Appliance, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Appliance) -> Unit) {
    var name by remember { mutableStateOf(a.name) }
    var watts by remember { mutableStateOf(if (a.watts > 0) a.watts.toString() else "") }
    var count by remember { mutableStateOf(a.count.toString()) }
    var day by remember { mutableStateOf(SolarCalc.fmtH(a.dayHours)) }
    var night by remember { mutableStateOf(SolarCalc.fmtH(a.nightHours)) }
    var motor by remember { mutableStateOf(a.motor) }
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    fun dbl(s: String) = s.replace('٫', '.').replace(',', '.').map { c -> if (c in '٠'..'٩') ('0' + (c - '٠')) else c }.joinToString("").toDoubleOrNull()
    val w = dbl(watts)?.toInt(); val c = dbl(count)?.toInt(); val dh = dbl(day); val nh = dbl(night)
    val ok = name.isNotBlank() && w != null && w > 0 && c != null && c > 0 && dh != null && nh != null && dh + nh <= 24
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (a.id == 0L) "إضافة جهاز" else "تعديل الجهاز") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (a.id == 0L) {
                Text("اختر جهازاً جاهزاً أو اكتب بنفسك:", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SolarCalc.presets.forEach { p ->
                        AssistChip(onClick = { name = p.name; watts = p.watts.toString(); day = SolarCalc.fmtH(p.day); night = SolarCalc.fmtH(p.night); motor = p.motor },
                            label = { Text(p.name) })
                    }
                }
            }
            OutlinedTextField(name, { name = it }, label = { Text("اسم الجهاز") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(watts, { watts = it }, label = { Text("القدرة (واط)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                OutlinedTextField(count, { count = it }, label = { Text("العدد") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(0.6f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(day, { day = it }, label = { Text("ساعات النهار") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                OutlinedTextField(night, { night = it }, label = { Text("ساعات الليل") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { motor = !motor }) {
                Checkbox(motor, { motor = it }); Text("فيه محرك أو ضاغط (ثلاجة، مضخة، مروحة…)")
            }
            if (motor && name.contains("ثلاج")) Text("للثلاجة اكتب ساعات عمل الضاغط الفعلية، لا 24 ساعة.", style = MaterialTheme.typography.bodySmall, color = Warn)
            if (dh != null && nh != null && dh + nh > 24) Text("مجموع الساعات أكثر من 24", color = Bad)
            if (onDelete != null) TextButton(onClick = onDelete) { Text("حذف الجهاز", color = Bad) }
        }
    }, confirmButton = {
        Button(onClick = { onSave(a.copy(name = name.trim(), watts = w!!, count = c!!, dayHours = dh!!, nightHours = nh!!, motor = motor)) }, enabled = ok) { Text("حفظ") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}

// ===================== learn =====================
@Composable
internal fun Learn(open: (Article) -> Unit) {
    var level by remember { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(level == 0, { level = 0 }, label = { Text("الكل") })
                levelNames.forEach { (k, n) -> FilterChip(level == k, { level = k }, label = { Text(n) }) }
            }
        }
        items(solarArticles.filter { level == 0 || it.level == level }, key = { it.id }) { a ->
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { open(a) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a.emoji, fontSize = 28.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, fontWeight = FontWeight.Bold)
                        Text(levelNames[a.level] ?: "", style = MaterialTheme.typography.labelSmall,
                            color = when (a.level) { 1 -> Good; 2 -> Warn; else -> Bad })
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArticleView(a: Article) {
    val lines = remember(a) { a.body.trim().lines().filter { it.isNotBlank() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Pill(levelNames[a.level] ?: "", when (a.level) { 1 -> Good; 2 -> Warn; else -> Bad }) }
        items(lines.size) { i ->
            val l = lines[i].trim()
            when {
                l.startsWith("## ") -> Text(l.removePrefix("## "), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp))
                l.startsWith("[[") -> Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Box(Modifier.padding(10.dp)) { SolarArt(l.removePrefix("[[").removeSuffix("]]")) }
                }
                l.startsWith("! ") -> Card(colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = .14f)), shape = RoundedCornerShape(14.dp)) {
                    Text("💡 " + l.removePrefix("! "), Modifier.padding(12.dp), lineHeight = 24.sp)
                }
                l.startsWith("• ") -> Row {
                    Text("•", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(18.dp))
                    Text(l.removePrefix("• "), lineHeight = 24.sp)
                }
                else -> Text(l, lineHeight = 26.sp)
            }
        }
    }
}
