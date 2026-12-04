package com.alma.toolbox

import com.alma.toolbox.scanner.Scanner
import com.alma.toolbox.screentime.ScreenTime
import org.junit.Assert.*
import org.junit.Test

class V115Test {
    @Test fun reminderBoxLines() {
        assertEquals("⏳ 1:45", ScreenTime.bubbleMessage("⏳ 1:45", "  ", null))
        assertEquals("⏳ 1:45\nقم وتحرك\n📿 سبحان الله", ScreenTime.bubbleMessage("⏳ 1:45", "قم وتحرك", "سبحان الله"))
        // adhkar on their own, without the counter
        assertEquals("📿 الحمد لله", ScreenTime.bubbleMessage(null, "", "الحمد لله"))
        assertTrue(ScreenTime.shortAdhkar.size >= 10)
        assertEquals(ScreenTime.shortAdhkar.size, ScreenTime.shortAdhkar.toSet().size)
    }

    @Test fun pageSizeFromCorners() {
        // a tilted A4-like page photographed at an angle
        val (w, h) = Scanner.outSize(floatArrayOf(100f, 120f, 900f, 100f, 950f, 1250f, 60f, 1200f))
        assertEquals(891, w)      // the longer of the top and bottom edges: hypot(890, 50)
        assertEquals(1151, h)     // the longer of the left and right edges: hypot(50, 1150)
        val (cw, ch) = Scanner.outSize(floatArrayOf(0f, 0f, 6000f, 0f, 6000f, 8000f, 0f, 8000f))
        assertEquals(Scanner.MAX_SIDE, ch); assertEquals(1800, cw)
    }

    @Test fun adaptiveBlackAndWhiteIgnoresShadow() {
        // left half lit, right half in shadow; one dark "ink" pixel in each half
        val w = 64; val h = 32
        val px = IntArray(w * h) { i -> val x = i % w; val v = if (x < 32) 230 else 110; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        fun ink(x: Int, y: Int, v: Int) { px[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        ink(10, 16, 40); ink(50, 16, 20)
        val out = Scanner.threshold(px, w, h)
        val black = 0xFF000000.toInt(); val white = -1
        assertEquals(black, out[16 * w + 10]); assertEquals(black, out[16 * w + 50])
        // the shadowed paper stays white, not black
        assertEquals(white, out[5 * w + 55]); assertEquals(white, out[5 * w + 5])
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("فاتورة-1-2", Scanner.safeName("فاتورة/1:2"))
        assertEquals("مستند", Scanner.safeName("   "))
    }
}
