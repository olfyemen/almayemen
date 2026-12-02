package com.alma.toolbox

import com.alma.toolbox.camera.Adjust
import com.alma.toolbox.camera.Looks
import com.alma.toolbox.camera.Stamp
import com.alma.toolbox.camera.StampValues
import com.alma.toolbox.expenses.ExCat
import com.alma.toolbox.expenses.Expense
import com.alma.toolbox.expenses.ExpensesData
import com.alma.toolbox.expenses.byCat
import com.alma.toolbox.expenses.level
import com.alma.toolbox.expenses.newAlerts
import com.alma.toolbox.expenses.total
import com.alma.toolbox.screentime.AppRule
import com.alma.toolbox.screentime.AppRules
import com.alma.toolbox.screentime.Block
import com.alma.toolbox.screentime.RulesData
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth

class V116Test {
    private val M = 60_000L
    private val today = "2026-12-02"

    @Test fun windowsAcrossMidnight() {
        assertTrue(AppRules.inWindow(23 * 60 + 30, 23 * 60, 6 * 60))
        assertTrue(AppRules.inWindow(5 * 60, 23 * 60, 6 * 60))
        assertFalse(AppRules.inWindow(12 * 60, 23 * 60, 6 * 60))
        assertTrue(AppRules.inWindow(17 * 60, 16 * 60, 18 * 60))
        assertFalse(AppRules.inWindow(18 * 60, 16 * 60, 18 * 60))   // end is exclusive
        assertFalse(AppRules.inWindow(10, -1, -1))
    }

    @Test fun ruleReasons() {
        val d = RulesData(sleepOn = true, sleepFrom = 23 * 60, sleepTo = 6 * 60)
        val yt = AppRule("yt", "يوتيوب", limitMin = 60, fromMin = 16 * 60, toMin = 22 * 60)
        val now = 1_000_000_000L
        // sleep beats everything, even for apps without rules
        assertEquals(Block.SLEEP, AppRules.reason(d, null, 0, now, today, 0))
        // outside the allowed hours
        assertEquals(Block.WINDOW, AppRules.reason(d, yt, 10 * 60, now, today, 0))
        // inside the hours, under the limit: fine
        assertNull(AppRules.reason(d, yt, 17 * 60, now, today, 30 * M))
        // limit reached, then extended
        assertEquals(Block.LIMIT, AppRules.reason(d, yt, 17 * 60, now, today, 60 * M))
        assertNull(AppRules.reason(d, yt.copy(extraDay = today, extraMin = 15), 17 * 60, now, today, 60 * M))
        // an extension from yesterday doesn't count
        assertEquals(Block.LIMIT, AppRules.reason(d, yt.copy(extraDay = "2026-12-01", extraMin = 15), 17 * 60, now, today, 60 * M))
        // countdown timer: open until the end, closed after it, only for that day
        val t = AppRule("g", "لعبة", timerEnd = now + 10 * M, timerDay = today)
        assertNull(AppRules.reason(RulesData(), t, 12 * 60, now, today, 0))
        assertEquals(Block.TIMER, AppRules.reason(RulesData(), t, 12 * 60, now + 10 * M, today, 0))
        assertNull(AppRules.reason(RulesData(), t, 12 * 60, now + 10 * M, "2026-12-03", 0))
    }

    @Test fun warningTimeLeft() {
        val now = 5_000_000L
        val r = AppRule("yt", "يوتيوب", limitMin = 60, timerEnd = now + 3 * M, timerDay = today)
        assertEquals(3 * M, AppRules.leftMs(r, now, today, 10 * M))       // timer ends first
        assertEquals(2 * M, AppRules.leftMs(r, now, today, 58 * M))       // limit ends first
        assertNull(AppRules.leftMs(AppRule("x", "x"), now, today, 0))
    }

    @Test fun weeklyReport() {
        val week = List(7) { 2 * 60 * M }
        assertTrue(AppRules.weeklyText(week, List(7) { 4 * 60 * M }).contains("أقل من الأسبوع الماضي بـ 50%"))
        assertTrue(AppRules.weeklyText(week, emptyList()).startsWith("المجموع 14 س 0 د"))
    }

    @Test fun expensesAndAlerts() {
        val d = ExpensesData(cats = listOf(ExCat(1, "أكل", "🍞", limit = 1000.0), ExCat(2, "قات", "🌿")), budget = 5000.0,
            items = listOf(Expense(1, 1, 700.0, "2026-12-01"), Expense(2, 2, 3000.0, "2026-12-01"), Expense(3, 1, 999.0, "2026-11-30")))
        val m = YearMonth.of(2026, 12)
        assertEquals(3700.0, d.total(m), 1e-9)
        assertEquals(700.0, d.byCat(m)[1]!!, 1e-9)
        assertEquals(80, level(800.0, 1000.0)); assertEquals(100, level(1000.0, 1000.0)); assertEquals(0, level(5.0, 0.0))
        // +150 food: the food limit reaches 80%, the budget (3850/5000) doesn't
        assertEquals(listOf("وصلت إلى 80% من حد «أكل»"), d.newAlerts(Expense(4, 1, 150.0, "2026-12-02")))
        // +1500 qat: the whole budget passes 100% (5200)
        assertEquals(listOf("تجاوزت ميزانية الشهر"), d.newAlerts(Expense(5, 2, 1500.0, "2026-12-02")))
        // last month's spending doesn't count this month
        assertTrue(d.newAlerts(Expense(6, 1, 10.0, "2026-12-02")).isEmpty())
    }

    @Test fun looksMath() {
        val id = Looks.byId("none").m
        val vivid = Looks.byId("vivid").m
        assertArrayEquals(vivid, Looks.concat(id, vivid), 1e-5f)
        assertArrayEquals(vivid, Looks.concat(vivid, id), 1e-5f)
        // grey stays grey through saturation and through the black & white look
        fun apply(m: FloatArray, v: Float) = (0..2).map { r -> m[r * 5] * v + m[r * 5 + 1] * v + m[r * 5 + 2] * v + m[r * 5 + 4] }
        apply(Looks.saturation(1.7f), 100f).forEach { assertEquals(100f, it, 0.05f) }
        apply(Looks.matrix(Looks.byId("bw"), Adjust()), 128f).forEach { assertEquals(128f, it, 0.5f) }
        assertEquals(15, Looks.all.size)
        assertEquals(Looks.all.size, Looks.all.map { it.id }.toSet().size)
    }

    @Test fun autoLevelsStretchesDullPhotos() {
        val h = IntArray(256); for (i in 60..180) h[i] = 100
        val (k, off) = Looks.autoLevels(h)
        assertTrue(k > 1.5f)
        val dark = k * 61 + off; val bright = k * 179 + off
        assertTrue("dark $dark", dark < 40f)          // dark end much darker
        assertTrue("bright $bright", bright > 215f)   // bright end much brighter
        assertEquals(255f - bright, dark, 2f)         // and evenly on both sides
        // a photo that already uses the whole range is only nudged, never clipped hard
        val wide = IntArray(256) { 10 }
        val (k2, off2) = Looks.autoLevels(wide)
        assertTrue(k2 * 3 + off2 > -10f && k2 * 252 + off2 < 265f)
        val flat = IntArray(256).also { it[128] = 1000 }
        assertEquals(1f to 0f, Looks.autoLevels(flat))
    }

    @Test fun stampTexts() {
        val v = StampValues(LocalDateTime.of(2026, 12, 2, 14, 5), "11 جمادى الآخرة 1448 هـ", "📍 صنعاء")
        assertEquals("2026/12/02", v.of(Stamp(1, "date")))
        assertEquals("02:05 م", v.of(Stamp(1, "time")))
        assertEquals("الأربعاء  2026/12/02", v.of(Stamp(1, "day")))
        assertEquals("التسليم:  2026/12/02", v.of(Stamp(1, "date", text = "التسليم:")))
        assertEquals("مرحبا", v.of(Stamp(1, "text", text = "مرحبا")))
        assertEquals("📍 صنعاء", v.of(Stamp(1, "location")))
    }
}
