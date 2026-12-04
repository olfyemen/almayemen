package com.alma.toolbox

import com.alma.toolbox.data.DataGuard
import com.alma.toolbox.data.DataMode
import com.alma.toolbox.screentime.AppRule
import com.alma.toolbox.screentime.AppRules
import com.alma.toolbox.screentime.Block
import com.alma.toolbox.screentime.RulesData
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class V117Test {
    private val M = 60_000L
    private val today = "2026-12-04"
    private val now = 2_000_000_000L

    @Test fun quickModes() {
        val focus = RulesData(mode = "focus", modeEnd = now + 60 * M)
        // focus closes only the distracting apps
        assertEquals(Block.FOCUS, AppRules.reason(focus, null, 600, now, today, 0, distracting = true))
        assertNull(AppRules.reason(focus, null, 600, now, today, 0, distracting = false))
        // family time closes everything (the service spares phone / WhatsApp / exempt apps)
        val family = RulesData(mode = "family", modeEnd = now + 30 * M)
        assertEquals(Block.FAMILY, AppRules.reason(family, null, 600, now, today, 0))
        assertTrue(Block.FAMILY.wholePhone && Block.SLEEP.wholePhone && !Block.FOCUS.wholePhone)
        // a finished mode does nothing, and needs no watcher
        assertNull(AppRules.reason(family, null, 600, now + 31 * M, today, 0))
        assertFalse(AppRules.active(family, now + 31 * M))
        assertTrue(AppRules.active(family, now))
    }

    @Test fun whatIsCutOffNow() {
        val d = RulesData(rules = listOf(
            AppRule("yt", "يوتيوب", limitMin = 60),
            AppRule("game", "لعبة", timerEnd = now - M, timerDay = today),
            AppRule("fb", "فيسبوك", fromMin = 16 * 60, toMin = 18 * 60),
        ), sleepOn = true, sleepFrom = 23 * 60, sleepTo = 6 * 60)
        // 10:00, YouTube at 70 min: YouTube (limit), the game (timer ended), Facebook (outside its hours)
        val (apps, whole) = AppRules.closedNow(d, 10 * 60, now, today, mapOf("yt" to 70 * M), emptySet())
        assertEquals(setOf("yt", "game", "fb"), apps)
        assertFalse(whole)
        // 17:00, YouTube at 30 min: only the game
        assertEquals(setOf("game"), AppRules.closedNow(d, 17 * 60, now, today, mapOf("yt" to 30 * M), emptySet()).first)
        // midnight: sleep closes the whole phone
        assertTrue(AppRules.closedNow(d, 0, now, today, emptyMap(), emptySet()).second)
        // focus mode adds the distracting apps
        val f = d.copy(sleepOn = false, mode = "focus", modeEnd = now + M)
        assertTrue("tiktok" in AppRules.closedNow(f, 17 * 60, now, today, emptyMap(), setOf("tiktok")).first)
    }

    @Test fun nextCheckTime() {
        val t = LocalDateTime.of(2026, 12, 4, 22, 0)
        val ms = { x: LocalDateTime -> x.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        // sleep at 23:00 is the next change
        assertEquals(ms(LocalDateTime.of(2026, 12, 4, 23, 0)), AppRules.nextChange(RulesData(sleepOn = true), t))
        // a timer ending sooner wins
        val timer = ms(t) + 10 * M
        assertEquals(timer, AppRules.nextChange(RulesData(sleepOn = true, rules = listOf(AppRule("g", "g", timerEnd = timer, timerDay = "2026-12-04"))), t))
        // nothing to watch: no alarm
        assertNull(AppRules.nextChange(RulesData(), t))
    }

    @Test fun userBlockingStillWorksWithRules() {
        // the pure decision is unchanged by the rules feature
        assertEquals(setOf("u"), DataGuard.blockedSet(DataMode.NORMAL, true, setOf("u"), emptySet(), setOf("a"), emptySet()))
    }
}
