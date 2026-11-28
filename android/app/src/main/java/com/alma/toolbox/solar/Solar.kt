package com.alma.toolbox.solar

import android.content.Context
import com.alma.toolbox.core.AppJson
import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.max

@Serializable
data class Appliance(
    val id: Long, val name: String, val watts: Int, val count: Int = 1,
    /** hours a day it runs while the sun is up / after sunset */
    val dayHours: Double = 0.0, val nightHours: Double = 0.0,
    /** has a motor/compressor: draws ~3× its power for a moment when starting */
    val motor: Boolean = false,
)

@Serializable
data class SolarData(
    val items: List<Appliance> = emptyList(),
    /** peak sun hours a day (Yemen: about 5.5–6.5) */
    val sunHours: Double = 5.5,
    /** "lithium" | "lead" */
    val battery: String = "lithium",
    val batteryV: Int = 12,
    val batteryAh: Int = 200,
    val panelW: Int = 550,
    /** days the batteries alone must cover (1 = one night) */
    val autonomy: Double = 1.0,
    /** 0 = choose automatically */
    val systemV: Int = 0,
)

data class SolarResult(
    val peakW: Int, val surgeW: Int, val dayWh: Double, val nightWh: Double, val totalWh: Double,
    val systemV: Int, val inverterW: Int,
    val batteryWh: Double, val batteryAhAtSystem: Double, val batSeries: Int, val batParallel: Int,
    val pvW: Double, val panels: Int, val controllerA: Int, val dailyProductionWh: Double,
    val notes: List<String>,
)

data class Preset(val name: String, val watts: Int, val day: Double, val night: Double, val motor: Boolean = false)

object SolarCalc {
    const val INVERTER_EFF = 0.90
    /** dust, heat, wiring and controller losses on the panels */
    const val PV_DERATE = 0.80

    val inverterSizes = listOf(300, 500, 1000, 1500, 2000, 3000, 3500, 4000, 5000, 6000, 8000, 10000, 12000, 15000)
    val controllerSizes = listOf(10, 20, 30, 40, 50, 60, 80, 100, 120, 150, 200, 250)

    fun dod(battery: String) = if (battery == "lead") 0.5 else 0.8
    fun chargeEff(battery: String) = if (battery == "lead") 0.85 else 0.95

    fun compute(d: SolarData): SolarResult {
        val peak = d.items.sumOf { it.watts * it.count }
        val maxMotor = d.items.filter { it.motor }.maxOfOrNull { it.watts * it.count } ?: 0
        val surge = peak + 2 * maxMotor // the biggest motor starting while everything else runs
        val dayWh = d.items.sumOf { it.watts * it.count * it.dayHours }
        val nightWh = d.items.sumOf { it.watts * it.count * it.nightHours }
        val total = dayWh + nightWh
        var sysV = if (d.systemV > 0) d.systemV else when { peak <= 1000 -> 12; peak <= 3000 -> 24; else -> 48 }
        if (d.batteryV > sysV) sysV = d.batteryV
        // inverters usually hold about twice their rating for a few seconds
        val needInv = max(peak * 1.25, surge / 2.0)
        val inv = inverterSizes.firstOrNull { it >= needInv } ?: (ceil(needInv / 1000).toInt() * 1000)
        // storage: tonight + any extra full days without sun
        val storeWh = nightWh + (d.autonomy - 1).coerceAtLeast(0.0) * total
        val batWh = if (storeWh <= 0) 0.0 else storeWh / (dod(d.battery) * INVERTER_EFF)
        val batAh = batWh / sysV
        val series = max(1, sysV / d.batteryV.coerceAtLeast(1))
        val parallel = if (batWh <= 0) 0 else max(1, ceil(batAh / d.batteryAh.coerceAtLeast(1)).toInt())
        // panels: all the day's energy, through inverter and battery losses, in the sun hours
        val pv = if (total <= 0) 0.0 else total / INVERTER_EFF / (if (nightWh > 0) chargeEff(d.battery) else 1.0) / (d.sunHours.coerceAtLeast(1.0) * PV_DERATE)
        val panels = if (pv <= 0) 0 else ceil(pv / d.panelW.coerceAtLeast(1)).toInt()
        val realPv = panels * d.panelW.toDouble()
        val ctrlNeed = realPv / sysV * 1.25
        val ctrl = if (realPv <= 0) 0 else controllerSizes.firstOrNull { it >= ctrlNeed } ?: ceil(ctrlNeed / 10).toInt() * 10
        val notes = buildList {
            if (d.battery == "lead" && series * parallel > 4) add("عدد بطاريات الرصاص كبير؛ بطاريات الليثيوم تحتاج عدداً أقل وتعيش أطول.")
            if (sysV == 12 && peak > 1000) add("الحمل كبير على نظام 12 فولت؛ نظام 24 أو 48 فولت أوفر في الكابلات وأقل حرارة.")
            if (maxMotor > 0) add("فيه أجهزة بمحرك: اختر إنفرتر بموجة نقية (Pure Sine) يتحمل تيار البدء.")
            if (d.items.any { it.watts >= 1500 && it.motor.not() && it.nightHours > 0 }) add("الأجهزة الحرارية (مكواة، سخان) تستهلك كثيراً؛ شغّلها نهاراً من الألواح لا ليلاً من البطارية.")
            if (ctrl > 100) add("تيار المنظم عالٍ؛ يمكن تقسيم الألواح على منظمين أو رفع جهد النظام.")
        }
        return SolarResult(peak, surge, dayWh, nightWh, total, sysV, inv, batWh, batAh, series, parallel, pv, panels, ctrl,
            realPv * d.sunHours * PV_DERATE, notes)
    }

    val presets = listOf(
        Preset("لمبة LED", 10, 2.0, 6.0), Preset("مروحة سقف", 75, 6.0, 6.0, true), Preset("مروحة طاولة", 45, 6.0, 4.0, true),
        Preset("تلفزيون 32 بوصة", 50, 3.0, 4.0), Preset("تلفزيون 50 بوصة", 100, 3.0, 4.0), Preset("رسيفر", 20, 3.0, 4.0),
        Preset("راوتر واي فاي", 10, 12.0, 12.0), Preset("شاحن جوال", 10, 2.0, 2.0), Preset("لابتوب", 60, 4.0, 2.0),
        Preset("كمبيوتر مكتبي", 200, 5.0, 1.0), Preset("كاميرات مراقبة", 15, 12.0, 12.0),
        Preset("ثلاجة صغيرة", 100, 6.0, 5.0, true), Preset("ثلاجة كبيرة", 200, 7.0, 6.0, true), Preset("فريزر", 250, 7.0, 6.0, true),
        Preset("غسالة ملابس", 500, 1.0, 0.0, true), Preset("مضخة ماء نصف حصان", 375, 1.0, 0.0, true), Preset("مضخة ماء 1 حصان", 750, 1.0, 0.0, true),
        Preset("مكيف 1 طن", 1000, 6.0, 4.0, true), Preset("مكواة ملابس", 1200, 0.3, 0.0), Preset("خلاط", 400, 0.1, 0.0, true),
        Preset("ميكروويف", 1200, 0.2, 0.0), Preset("سخان ماء كهربائي", 2000, 1.0, 0.0),
    )

    fun shareText(d: SolarData, r: SolarResult): String = buildString {
        appendLine("☀️ حساب منظومة طاقة شمسية — حقيبة الما")
        d.items.forEach { appendLine("• ${it.name} ×${it.count}: ${it.watts}W، نهار ${fmtH(it.dayHours)} س، ليل ${fmtH(it.nightHours)} س") }
        appendLine("الاستهلاك اليومي: ${wh(r.totalWh)} (ليلاً ${wh(r.nightWh)})")
        appendLine("أقصى حمل: ${r.peakW}W · جهد النظام: ${r.systemV}V")
        appendLine("الإنفرتر: ${kw(r.inverterW)} موجة نقية")
        appendLine("الألواح: ${r.panels} × ${d.panelW}W = ${kw(r.panels * d.panelW)}")
        if (r.batParallel > 0) appendLine("البطاريات (${if (d.battery == "lead") "رصاص/جل" else "ليثيوم"}): ${r.batSeries * r.batParallel} × ${d.batteryV}V ${d.batteryAh}Ah (${r.batSeries} توالي × ${r.batParallel} توازي)")
        if (r.controllerA > 0) appendLine("المنظم: MPPT ${r.controllerA}A")
        append("تقدير تقريبي؛ راجع فنياً قبل الشراء.")
    }

    fun fmtH(h: Double) = if (h == h.toLong().toDouble()) h.toLong().toString() else String.format(java.util.Locale.US, "%.1f", h)
    fun wh(v: Double) = if (v >= 1000) String.format(java.util.Locale.US, "%.2f kWh", v / 1000) else String.format(java.util.Locale.US, "%.0f Wh", v)
    fun kw(w: Int) = if (w >= 1000) String.format(java.util.Locale.US, "%.1f kW", w / 1000.0).replace(".0 ", " ") else "$w W"

    // ---- storage ----
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("solar", 0)
    fun load(ctx: Context): SolarData = runCatching { AppJson.decodeFromString(SolarData.serializer(), prefs(ctx).getString("data", null)!!) }.getOrDefault(SolarData())
    fun save(ctx: Context, d: SolarData) = prefs(ctx).edit().putString("data", AppJson.encodeToString(SolarData.serializer(), d)).apply()
}
