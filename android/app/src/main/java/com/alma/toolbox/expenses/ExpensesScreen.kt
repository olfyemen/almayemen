package com.alma.toolbox.expenses

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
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
import com.alma.toolbox.ledger.Ledger
import com.alma.toolbox.ui.*
import java.time.LocalDate
import java.time.YearMonth

private val MonthNames = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
private fun YearMonth.label() = "${MonthNames[monthValue - 1]} $year"

@Composable
fun ExpensesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf(Expenses.load(ctx)) }
    fun set(n: ExpensesData) { d = n; Expenses.save(ctx, n) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var edit by remember { mutableStateOf<Expense?>(null) }
    var settings by remember { mutableStateOf(false) }
    var catFilter by remember { mutableStateOf<Long?>(null) }

    val total = d.total(month)
    val last = d.total(month.minusMonths(1))
    val by = d.byCat(month)
    val list = d.inMonth(month).filter { catFilter == null || it.catId == catFilter }.sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id })

    fun add(e: Expense) {
        val alerts = d.newAlerts(e)
        set(d.copy(items = d.items.filter { it.id != e.id } + e))
        if (alerts.isNotEmpty()) {
            Toast.makeText(ctx, "⚠ " + alerts.joinToString(" · "), Toast.LENGTH_LONG).show()
            if (com.alma.toolbox.core.Notify.canPost(ctx)) {
                val n = androidx.core.app.NotificationCompat.Builder(ctx, com.alma.toolbox.core.Notify.CH_INFO).setSmallIcon(com.alma.toolbox.R.drawable.ic_notify)
                    .setContentTitle("💰 تنبيه المصاريف").setContentText(alerts.joinToString(" · ")).setAutoCancel(true)
                    .setContentIntent(com.alma.toolbox.core.Notify.openApp(ctx, "expenses", 77)).build()
                com.alma.toolbox.core.Notify.nm(ctx).notify(7701, n)
            }
        }
    }

    ToolScaffold("💰 مصاريف البيت", onBack, actions = {
        IconButton(onClick = {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Expenses.summary(d, month, month.label())), "مشاركة الملخص"))
        }) { Icon(Icons.Default.Share, "مشاركة") }
        IconButton(onClick = { settings = true }) { Icon(Icons.Default.Settings, "الإعدادات") }
    }, bottomBar = { QuickAdd(d) { add(it) } }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { month = month.minusMonths(1) }) { Text("→ السابق") }
                    Text(month.label(), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    TextButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.now()) { Text("التالي ←") }
                }
            }
            item {
                SectionCard {
                    Text("مصاريف الشهر", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
                    Text("${Expenses.num(total)} ${d.currency}", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                    if (d.budget > 0) {
                        val lv = level(total, d.budget)
                        LinearProgressIndicator(progress = { (total / d.budget).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(10.dp),
                            color = when (lv) { 100 -> Bad; 80 -> Warn; else -> Good })
                        Text(if (total <= d.budget) "المتبقي من الميزانية ${Expenses.num(d.budget - total)}" else "⛔ تجاوزت الميزانية بـ ${Expenses.num(total - d.budget)}",
                            fontWeight = FontWeight.SemiBold)
                    }
                    if (d.income > 0) Text("الدخل ${Expenses.num(d.income)} · ${if (d.income >= total) "الفائض ${Expenses.num(d.income - total)}" else "العجز ${Expenses.num(total - d.income)}"}",
                        style = MaterialTheme.typography.bodySmall)
                    if (last > 0) {
                        val ch = ((total - last) / last * 100).toInt()
                        Text("الشهر الماضي ${Expenses.num(last)}" + when { ch > 0 -> " · أكثر بـ $ch%"; ch < 0 -> " · أقل بـ ${-ch}% 👏"; else -> "" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            if (by.isNotEmpty()) item {
                SectionCard(title = "حسب الباب") {
                    val max = maxOf(by.values.maxOrNull() ?: 1.0, 1.0)
                    d.cats.filter { (by[it.id] ?: 0.0) > 0 || it.limit > 0 }.sortedByDescending { by[it.id] ?: 0.0 }.forEach { c ->
                        val v = by[c.id] ?: 0.0
                        val ref = if (c.limit > 0) c.limit else max
                        Column(Modifier.fillMaxWidth().clickable { catFilter = if (catFilter == c.id) null else c.id }) {
                            Row {
                                Text("${c.emoji} ${c.name}", Modifier.weight(1f), fontWeight = if (catFilter == c.id) FontWeight.ExtraBold else FontWeight.Normal)
                                Text(Expenses.num(v) + if (c.limit > 0) " / ${Expenses.num(c.limit)}" else "", fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(progress = { (v / ref).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp),
                                color = when (level(v, c.limit)) { 100 -> Bad; 80 -> Warn; else -> MaterialTheme.colorScheme.primary })
                        }
                    }
                    if (catFilter != null) TextButton(onClick = { catFilter = null }) { Text("عرض كل الأبواب") }
                }
            }
            if (list.isEmpty()) item { EmptyState("💰", "لا مصاريف مسجلة في ${month.label()}", "اكتب المبلغ في الأسفل واختر الباب") }
            var lastDay = ""
            list.forEach { e ->
                if (e.date != lastDay) { lastDay = e.date; val dd = e.date; item(key = "h$dd") { Text(fmtDate(dd), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) } }
                item(key = e.id) {
                    val c = d.cats.firstOrNull { it.id == e.catId }
                    Card(Modifier.fillMaxWidth().clickable { edit = e }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c?.emoji ?: "📦", fontSize = 22.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.note.ifBlank { c?.name ?: "" }, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (e.note.isNotBlank()) Text(c?.name ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Text(Expenses.num(e.amount), fontWeight = FontWeight.ExtraBold, color = Bad)
                        }
                    }
                }
            }
        }
    }
    edit?.let { e -> EditDialog(d, e, onDismiss = { edit = null }, onDelete = { set(d.copy(items = d.items.filter { it.id != e.id })); edit = null }) { add(it); edit = null } }
    if (settings) SettingsDialog(d, { settings = false }) { set(it); settings = false }
}

@Composable
private fun QuickAdd(d: ExpensesData, onAdd: (Expense) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var cat by remember { mutableLongStateOf(d.cats.firstOrNull()?.id ?: 1L) }
    val parsed = Ledger.parseAmount(amount)
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.cats.forEach { c -> FilterChip(cat == c.id, { cat = c.id }, label = { Text("${c.emoji} ${c.name}") }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(amount, { amount = it }, placeholder = { Text("المبلغ") }, singleLine = true, modifier = Modifier.weight(0.9f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = if (parsed != null && amount.any { it in "+-*/×÷" }) ({ Text("= ${Expenses.num(parsed)}") }) else null)
                OutlinedTextField(note, { note = it }, placeholder = { Text("ملاحظة") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { onAdd(Expense(newId(), cat, parsed!!, LocalDate.now().toString(), note.trim())); amount = ""; note = "" },
                    enabled = parsed != null && parsed > 0) { Text("➕") }
            }
        }
    }
}

@Composable
private fun EditDialog(d: ExpensesData, e: Expense, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (Expense) -> Unit) {
    val ctx = LocalContext.current
    var amount by remember { mutableStateOf(Expenses.num(e.amount).replace(",", "")) }
    var note by remember { mutableStateOf(e.note) }
    var cat by remember { mutableLongStateOf(e.catId) }
    var date by remember { mutableStateOf(runCatching { LocalDate.parse(e.date) }.getOrDefault(LocalDate.now())) }
    val parsed = Ledger.parseAmount(amount)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("تعديل المصروف") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(note, { note = it }, label = { Text("ملاحظة") }, singleLine = true)
            AssistChip(onClick = { pickDate(ctx, date) { date = it } }, label = { Text(date.format(dateFmt)) })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                d.cats.forEach { c -> FilterChip(cat == c.id, { cat = c.id }, label = { Text("${c.emoji} ${c.name}") }) }
            }
            TextButton(onClick = onDelete) { Text("حذف", color = Bad) }
        }
    }, confirmButton = { Button(onClick = { onSave(e.copy(amount = parsed!!, note = note.trim(), catId = cat, date = date.toString())) }, enabled = parsed != null && parsed > 0) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}

@Composable
private fun SettingsDialog(d: ExpensesData, onDismiss: () -> Unit, onSave: (ExpensesData) -> Unit) {
    var cur by remember { mutableStateOf(d.currency) }
    var budget by remember { mutableStateOf(if (d.budget > 0) Expenses.num(d.budget).replace(",", "") else "") }
    var income by remember { mutableStateOf(if (d.income > 0) Expenses.num(d.income).replace(",", "") else "") }
    var cats by remember { mutableStateOf(d.cats) }
    var newCat by remember { mutableStateOf("") }
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("إعدادات المصاريف") }, text = {
        Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cur, { cur = it }, label = { Text("العملة") }, singleLine = true)
            OutlinedTextField(budget, { budget = it }, label = { Text("ميزانية الشهر (اختياري)") }, singleLine = true, keyboardOptions = num)
            OutlinedTextField(income, { income = it }, label = { Text("دخل الشهر (اختياري)") }, singleLine = true, keyboardOptions = num)
            Text("الأبواب وحد كل باب (اختياري)", fontWeight = FontWeight.Bold)
            cats.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.emoji)
                    OutlinedTextField(c.name, { v -> cats = cats.map { if (it.id == c.id) it.copy(name = v) else it } }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(if (c.limit > 0) Expenses.num(c.limit).replace(",", "") else "", { v ->
                        cats = cats.map { if (it.id == c.id) it.copy(limit = Ledger.parseAmount(v) ?: 0.0) else it } },
                        placeholder = { Text("الحد") }, singleLine = true, keyboardOptions = num, modifier = Modifier.width(96.dp))
                    if (cats.size > 1) Text("✕", Modifier.clickable { cats = cats.filter { it.id != c.id } }.padding(6.dp), color = Bad)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newCat, { newCat = it }, placeholder = { Text("باب جديد") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = { cats = cats + ExCat(newId(), newCat.trim(), "🏷️"); newCat = "" }, enabled = newCat.isNotBlank()) { Text("إضافة") }
            }
            Text("حذف باب لا يحذف مصاريفه، لكنها تظهر بلا باب.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }, confirmButton = {
        Button(onClick = { onSave(d.copy(currency = cur.trim().ifEmpty { "ريال" }, budget = Ledger.parseAmount(budget) ?: 0.0, income = Ledger.parseAmount(income) ?: 0.0,
            cats = cats.filter { it.name.isNotBlank() })) }) { Text("حفظ") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } })
}
