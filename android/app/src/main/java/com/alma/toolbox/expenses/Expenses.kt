package com.alma.toolbox.expenses

import android.content.Context
import com.alma.toolbox.core.AppJson
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth

@Serializable
data class ExCat(val id: Long, val name: String, val emoji: String, val limit: Double = 0.0)

@Serializable
data class Expense(val id: Long, val catId: Long, val amount: Double, val date: String = LocalDate.now().toString(), val note: String = "")

@Serializable
data class ExpensesData(
    val cats: List<ExCat> = listOf(
        ExCat(1, "أكل وتموين", "🍞"), ExCat(2, "قات", "🌿"), ExCat(3, "مواصلات وبترول", "🚌"),
        ExCat(4, "فواتير (كهرباء، ماء، نت)", "💡"), ExCat(5, "إيجار", "🏠"), ExCat(6, "صحة وعلاج", "🩺"),
        ExCat(7, "تعليم", "🎓"), ExCat(8, "ملابس", "👕"), ExCat(9, "مناسبات وهدايا", "🎁"), ExCat(10, "أخرى", "📦"),
    ),
    val items: List<Expense> = emptyList(),
    val currency: String = "ريال",
    /** monthly budget for everything, 0 = none */
    val budget: Double = 0.0,
    /** monthly income, 0 = not set */
    val income: Double = 0.0,
)

fun ExpensesData.inMonth(m: YearMonth) = items.filter { it.date.startsWith(m.toString()) }
fun ExpensesData.total(m: YearMonth) = inMonth(m).sumOf { it.amount }
fun ExpensesData.byCat(m: YearMonth): Map<Long, Double> = inMonth(m).groupBy { it.catId }.mapValues { (_, l) -> l.sumOf { it.amount } }

/** Pure: alert level (0, 80, 100) of [spent] against [limit]. */
fun level(spent: Double, limit: Double): Int = when {
    limit <= 0 -> 0
    spent >= limit -> 100
    spent >= limit * 0.8 -> 80
    else -> 0
}

/** Pure: warnings caused by adding [e] — the ones that crossed a level just now. */
fun ExpensesData.newAlerts(e: Expense): List<String> {
    val m = YearMonth.parse(e.date.take(7))
    val before = copy(items = items.filter { it.id != e.id })
    val after = before.copy(items = before.items + e)
    val out = mutableListOf<String>()
    val lb = level(before.total(m), budget); val la = level(after.total(m), budget)
    if (la > lb) out += if (la == 100) "تجاوزت ميزانية الشهر" else "وصلت إلى 80% من ميزانية الشهر"
    cats.firstOrNull { it.id == e.catId }?.let { c ->
        val cb = level(before.byCat(m)[c.id] ?: 0.0, c.limit); val ca = level(after.byCat(m)[c.id] ?: 0.0, c.limit)
        if (ca > cb) out += if (ca == 100) "تجاوزت حد «${c.name}»" else "وصلت إلى 80% من حد «${c.name}»"
    }
    return out
}

object Expenses {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("expenses", 0)
    fun load(ctx: Context): ExpensesData = runCatching { AppJson.decodeFromString(ExpensesData.serializer(), prefs(ctx).getString("data", null)!!) }.getOrDefault(ExpensesData())
    fun save(ctx: Context, d: ExpensesData) = prefs(ctx).edit().putString("data", AppJson.encodeToString(ExpensesData.serializer(), d)).apply()

    fun num(v: Double): String = com.alma.toolbox.ui.fmtNum(v)

    fun summary(d: ExpensesData, m: YearMonth, monthName: String): String = buildString {
        appendLine("💰 مصاريف $monthName — حقيبة الما")
        val by = d.byCat(m)
        d.cats.filter { (by[it.id] ?: 0.0) > 0 }.sortedByDescending { by[it.id] }.forEach { c -> appendLine("${c.emoji} ${c.name}: ${num(by[c.id]!!)} ${d.currency}") }
        appendLine("المجموع: ${num(d.total(m))} ${d.currency}")
        if (d.budget > 0) appendLine("الميزانية: ${num(d.budget)} · المتبقي: ${num(d.budget - d.total(m))}")
        if (d.income > 0) append("الدخل: ${num(d.income)} · الفائض: ${num(d.income - d.total(m))}")
    }.trim()
}
