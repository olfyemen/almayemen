package com.alma.toolbox.screentime

import android.content.Context
import com.alma.toolbox.core.AppJson
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Per-app rules: a daily limit, allowed hours, or a countdown timer. Plus «sleep mode» for the whole phone.
 * When a rule ends, the app is covered, sent home and its background process is closed.
 */
@Serializable
data class AppRule(
    val pkg: String,
    val name: String,
    /** minutes a day, 0 = none */
    val limitMin: Int = 0,
    /** allowed only between these minutes of the day, -1 = any time */
    val fromMin: Int = -1,
    val toMin: Int = -1,
    /** countdown: allowed until this time, then closed for the rest of that day; 0 = no timer */
    val timerEnd: Long = 0,
    val timerDay: String = "",
    /** extra minutes the user granted today on top of the limit */
    val extraDay: String = "",
    val extraMin: Int = 0,
)

@Serializable
data class RulesData(
    val rules: List<AppRule> = emptyList(),
    val sleepOn: Boolean = false,
    val sleepFrom: Int = 23 * 60,
    val sleepTo: Int = 6 * 60,
    val weekly: Boolean = true,
    /** quick mode: "focus" (distracting apps) | "family" (everything but the allowed) | "" */
    val mode: String = "",
    val modeEnd: Long = 0,
    /** when a rule closes an app: pause its sound, and cut its internet (needs the VPN consent) */
    val muteOnClose: Boolean = true,
    val netOnClose: Boolean = true,
)

enum class Block(val emoji: String, val title: String) {
    SLEEP("🌙", "وقت النوم"), WINDOW("🕘", "خارج الوقت المسموح"), LIMIT("⏱", "انتهى حد اليوم"), TIMER("⏳", "انتهى المؤقت"),
    FOCUS("🎯", "وضع التركيز"), FAMILY("👨‍👩‍👧", "وقت العائلة");
    /** blocks every app except the always-allowed ones, not just one app */
    val wholePhone get() = this == SLEEP || this == FAMILY
}

object AppRules {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("approles", 0)
    fun load(ctx: Context): RulesData = runCatching { AppJson.decodeFromString(RulesData.serializer(), prefs(ctx).getString("data", null)!!) }.getOrDefault(RulesData())
    fun save(ctx: Context, d: RulesData) {
        prefs(ctx).edit().putString("data", AppJson.encodeToString(RulesData.serializer(), d)).apply()
        ScreenTime.sync(ctx); scheduleWeekly(ctx); scheduleNext(ctx)
        ScreenTime.check(ctx)
    }
    fun update(ctx: Context, f: (RulesData) -> RulesData) = save(ctx, f(load(ctx)))
    fun upsert(ctx: Context, r: AppRule) = update(ctx) { d -> d.copy(rules = d.rules.filter { it.pkg != r.pkg } + r) }
    fun remove(ctx: Context, pkg: String) = update(ctx) { d -> d.copy(rules = d.rules.filter { it.pkg != pkg }) }

    /** Anything that needs the watcher running. */
    fun active(d: RulesData, now: Long = System.currentTimeMillis()) =
        d.sleepOn || modeOn(d, now) || d.rules.any { it.limitMin > 0 || it.fromMin >= 0 || it.timerEnd > 0 }

    fun modeOn(d: RulesData, now: Long = System.currentTimeMillis()) = d.mode.isNotEmpty() && now < d.modeEnd

    fun startMode(ctx: Context, kind: String, minutes: Int) =
        update(ctx) { it.copy(mode = kind, modeEnd = System.currentTimeMillis() + minutes * 60_000L) }
    fun endMode(ctx: Context) = update(ctx) { it.copy(mode = "", modeEnd = 0) }
    fun modeName(kind: String) = if (kind == "family") "👨‍👩‍👧 وقت العائلة" else "🎯 وضع التركيز"

    /** Pure: is [now] (minutes of the day) inside [from, to)? Works across midnight (23:00 → 06:00). */
    fun inWindow(now: Int, from: Int, to: Int): Boolean = when {
        from < 0 || to < 0 || from == to -> false
        from < to -> now in from until to
        else -> now >= from || now < to
    }

    fun extraToday(r: AppRule, today: String) = if (r.extraDay == today) r.extraMin else 0

    /**
     * Pure: why an app must be closed now, or null. [usedMs] = its use today, [r] its rule (if any),
     * [distracting] = is it on the user's distracting list (for the focus mode).
     */
    fun reason(d: RulesData, r: AppRule?, nowMin: Int, nowMs: Long, today: String, usedMs: Long, distracting: Boolean = false): Block? {
        if (d.sleepOn && inWindow(nowMin, d.sleepFrom, d.sleepTo)) return Block.SLEEP
        if (modeOn(d, nowMs)) {
            if (d.mode == "family") return Block.FAMILY
            if (d.mode == "focus" && distracting) return Block.FOCUS
        }
        if (r == null) return null
        if (r.timerEnd > 0 && r.timerDay == today && nowMs >= r.timerEnd) return Block.TIMER
        if (r.fromMin >= 0 && r.toMin >= 0 && r.fromMin != r.toMin && !inWindow(nowMin, r.fromMin, r.toMin)) return Block.WINDOW
        if (r.limitMin > 0 && usedMs >= (r.limitMin + extraToday(r, today)) * 60_000L) return Block.LIMIT
        return null
    }

    /** Pure: minutes left before the timer or the limit ends (for the warning box), or null. */
    fun leftMs(r: AppRule, nowMs: Long, today: String, usedMs: Long): Long? {
        val t = if (r.timerEnd > 0 && r.timerDay == today && nowMs < r.timerEnd) r.timerEnd - nowMs else null
        val l = if (r.limitMin > 0) (r.limitMin + extraToday(r, today)) * 60_000L - usedMs else null
        return listOfNotNull(t, l).filter { it > 0 }.minOrNull()
    }

    /**
     * Pure: what to cut off right now. Returns the apps closed by their own rules, and whether the
     * whole phone is closed (sleep / family time) so the caller blocks every app but the allowed ones.
     */
    fun closedNow(d: RulesData, nowMin: Int, nowMs: Long, today: String, use: Map<String, Long>, distracting: Set<String>): Pair<Set<String>, Boolean> {
        val whole = (d.sleepOn && inWindow(nowMin, d.sleepFrom, d.sleepTo)) || (modeOn(d, nowMs) && d.mode == "family")
        val apps = d.rules.filter { reason(d.copy(sleepOn = false, mode = ""), it, nowMin, nowMs, today, use[it.pkg] ?: 0L) != null }.map { it.pkg }.toSet() +
            (if (modeOn(d, nowMs) && d.mode == "focus") distracting else emptySet())
        return apps to whole
    }

    /** Pure: the next moment something may change (a timer ends, a window or sleep starts/ends, a mode ends), or null. */
    fun nextChange(d: RulesData, now: java.time.LocalDateTime): Long? {
        val zone = ZoneId.systemDefault()
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        fun at(min: Int): Long { var t = now.toLocalDate().atTime(min / 60, min % 60); if (!t.isAfter(now)) t = t.plusDays(1); return t.atZone(zone).toInstant().toEpochMilli() }
        val times = mutableListOf<Long>()
        if (d.sleepOn) { times += at(d.sleepFrom); times += at(d.sleepTo) }
        if (d.modeEnd > nowMs) times += d.modeEnd
        d.rules.forEach { r ->
            if (r.timerEnd > nowMs) times += r.timerEnd
            if (r.fromMin >= 0 && r.toMin >= 0 && r.fromMin != r.toMin) { times += at(r.fromMin); times += at(r.toMin) }
            if (r.timerEnd > 0 || r.limitMin > 0) times += at(0) // a new day lifts timers and limits
        }
        return times.minOrNull()
    }

    fun scheduleNext(ctx: Context) {
        val n = nextChange(load(ctx), LocalDateTime.now())
        if (n == null) com.alma.toolbox.core.Alarms.cancel(ctx, "alma://rulecheck/0")
        else com.alma.toolbox.core.Alarms.set(ctx, "alma://rulecheck/0", n + 1000)
    }

    fun startTimer(ctx: Context, pkg: String, name: String, minutes: Int) {
        val old = load(ctx).rules.firstOrNull { it.pkg == pkg } ?: AppRule(pkg, name)
        upsert(ctx, old.copy(timerEnd = System.currentTimeMillis() + minutes * 60_000L, timerDay = LocalDate.now().toString()))
    }
    fun stopTimer(ctx: Context, pkg: String) = load(ctx).rules.firstOrNull { it.pkg == pkg }?.let { upsert(ctx, it.copy(timerEnd = 0, timerDay = "")) }
    fun addExtra(ctx: Context, pkg: String, min: Int) = load(ctx).rules.firstOrNull { it.pkg == pkg }?.let {
        val today = LocalDate.now().toString()
        upsert(ctx, it.copy(extraDay = today, extraMin = extraToday(it, today) + min))
    }

    fun fmtMin(m: Int) = String.format(java.util.Locale.US, "%d:%02d", m / 60, m % 60)

    fun describe(r: AppRule, today: String = LocalDate.now().toString()): String = listOfNotNull(
        if (r.limitMin > 0) "⏱ ${ScreenTime.fmt(r.limitMin * 60_000L)} يومياً" else null,
        if (r.fromMin >= 0 && r.toMin >= 0 && r.fromMin != r.toMin) "🕘 من ${fmtMin(r.fromMin)} إلى ${fmtMin(r.toMin)}" else null,
        if (r.timerEnd > 0 && r.timerDay == today) {
            val left = r.timerEnd - System.currentTimeMillis()
            if (left > 0) "⏳ مؤقت: باقي ${ScreenTime.clock(left)}" else "⏳ انتهى المؤقت (مغلق اليوم)"
        } else null,
    ).joinToString(" · ").ifEmpty { "بلا قيود" }

    // ---------- weekly report, Friday evening ----------
    fun scheduleWeekly(ctx: Context) {
        if (!load(ctx).weekly || !ScreenTime.hasUsage(ctx)) { com.alma.toolbox.core.Alarms.cancel(ctx, "alma://stweekly/0"); return }
        var at = LocalDate.now().with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)).atTime(20, 0)
        if (!at.isAfter(LocalDateTime.now())) at = at.plusWeeks(1)
        com.alma.toolbox.core.Alarms.set(ctx, "alma://stweekly/0", at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }

    /** Pure: the report text from this week's and last week's daily totals. */
    fun weeklyText(thisWeek: List<Long>, lastWeek: List<Long>): String {
        val a = thisWeek.sum(); val b = lastWeek.sum()
        val avg = a / thisWeek.count { it > 0 }.coerceAtLeast(1)
        val change = if (b > 0) ((a - b) * 100 / b).toInt() else null
        return "المجموع ${ScreenTime.fmt(a)} · المعدل اليومي ${ScreenTime.fmt(avg)}" + when {
            change == null -> ""
            change < 0 -> " · أقل من الأسبوع الماضي بـ ${-change}% 👏"
            change > 0 -> " · أكثر من الأسبوع الماضي بـ $change%"
            else -> " · مثل الأسبوع الماضي"
        }
    }

    fun fireWeekly(ctx: Context) {
        val today = LocalDate.now()
        val thisW = (0..6).map { ScreenTime.total(ctx, today.minusDays(it.toLong())) }
        val lastW = (7..13).map { ScreenTime.total(ctx, today.minusDays(it.toLong())) }
        val top = ScreenTime.day(ctx, today).apps.entries.sortedByDescending { it.value }.take(3).mapNotNull { (p, ms) ->
            runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString() + " " + ScreenTime.fmt(ms) }.getOrNull()
        }
        if (com.alma.toolbox.core.Notify.canPost(ctx)) {
            val n = androidx.core.app.NotificationCompat.Builder(ctx, com.alma.toolbox.core.Notify.CH_INFO).setSmallIcon(com.alma.toolbox.R.drawable.ic_notify)
                .setContentTitle("📊 تقرير وقت الاستخدام لهذا الأسبوع")
                .setContentText(weeklyText(thisW, lastW))
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(weeklyText(thisW, lastW) +
                    if (top.isNotEmpty()) "\nالأكثر اليوم: " + top.joinToString("، ") else ""))
                .setAutoCancel(true).setContentIntent(com.alma.toolbox.core.Notify.openApp(ctx, "screen", 76)).build()
            com.alma.toolbox.core.Notify.nm(ctx).notify(7601, n)
        }
        scheduleWeekly(ctx)
    }
}
