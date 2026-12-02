package com.alma.toolbox.camera

import kotlinx.serialization.Serializable

/**
 * Colour looks as 4×5 colour matrices (same maths Android's ColorMatrix uses), so the live preview
 * and the saved photo look the same, with no image files in the app.
 */
data class Look(val id: String, val name: String, val m: FloatArray, val vignette: Float = 0f)

@Serializable
data class Adjust(
    val brightness: Float = 0f,   // -1..1
    val contrast: Float = 1f,     // 0.5..1.6
    val saturation: Float = 1f,   // 0..2
    val warmth: Float = 0f,       // -1..1
    val vignette: Float = 0f,     // 0..1, added to the look's own
)

object Looks {
    private val I = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

    /** Pure: a · b (apply b first, then a), both 4×5 row-major. */
    fun concat(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(20)
        for (r in 0 until 4) {
            for (c in 0 until 5) {
                var v = if (c == 4) a[r * 5 + 4] else 0f
                for (k in 0 until 4) v += a[r * 5 + k] * b[k * 5 + c]
                o[r * 5 + c] = v
            }
        }
        return o
    }

    fun saturation(s: Float): FloatArray {
        val lr = 0.213f * (1 - s); val lg = 0.715f * (1 - s); val lb = 0.072f * (1 - s)
        return floatArrayOf(lr + s, lg, lb, 0f, 0f, lr, lg + s, lb, 0f, 0f, lr, lg, lb + s, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    }
    /** contrast around mid-grey, then a brightness offset (in 0..255 units) */
    fun contrast(k: Float, offset: Float = 0f): FloatArray { val t = 128f * (1 - k) + offset
        return floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f) }
    fun scale(r: Float, g: Float, b: Float, off: Float = 0f) = floatArrayOf(r, 0f, 0f, 0f, off, 0f, g, 0f, 0f, off, 0f, 0f, b, 0f, off, 0f, 0f, 0f, 1f, 0f)
    private val sepia = floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    private fun mix(a: FloatArray, b: FloatArray, t: Float) = FloatArray(20) { a[it] * (1 - t) + b[it] * t }

    val all = listOf(
        Look("none", "طبيعي", I),
        Look("vivid", "حيوي", concat(contrast(1.1f), saturation(1.35f))),
        Look("warm", "دافئ", scale(1.08f, 1.0f, 0.9f, 4f)),
        Look("cool", "بارد", scale(0.92f, 1.0f, 1.08f)),
        Look("golden", "ساعة ذهبية", concat(scale(1.12f, 1.03f, 0.85f, 8f), saturation(1.1f)), .25f),
        Look("cinema", "سينمائي", concat(contrast(1.12f, -6f), floatArrayOf(1.10f, -0.05f, -0.05f, 0f, 6f, 0f, 1.0f, 0f, 0f, 0f, -0.08f, 0.04f, 1.04f, 0f, 4f, 0f, 0f, 0f, 1f, 0f)), .35f),
        Look("drama", "درامي", concat(contrast(1.35f, -12f), saturation(0.8f)), .4f),
        Look("matte", "باهت ناعم", concat(contrast(0.85f, 16f), saturation(0.85f))),
        Look("portrait", "بورتريه", concat(contrast(0.95f, 8f), concat(scale(1.04f, 1.0f, 0.97f), saturation(0.95f))), .15f),
        Look("food", "طعام", concat(contrast(1.05f, 6f), concat(scale(1.04f, 1.0f, 0.96f), saturation(1.25f)))),
        Look("night", "ليلي أزرق", concat(contrast(1.1f), scale(0.85f, 0.95f, 1.15f)), .3f),
        Look("classic", "كلاسيكي", sepia, .35f),
        Look("oldfilm", "فيلم قديم", concat(contrast(0.88f, 14f), mix(I, sepia, 0.55f)), .5f),
        Look("bw", "أبيض وأسود", concat(contrast(1.2f), saturation(0f)), .2f),
        Look("bwsoft", "رمادي ناعم", concat(contrast(0.9f, 10f), saturation(0f))),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()

    /** The full matrix: look, then the user's sliders. */
    fun matrix(look: Look, a: Adjust): FloatArray {
        var m = look.m
        if (a.warmth != 0f) m = concat(scale(1 + 0.12f * a.warmth, 1f, 1 - 0.12f * a.warmth), m)
        if (a.saturation != 1f) m = concat(saturation(a.saturation), m)
        if (a.contrast != 1f || a.brightness != 0f) m = concat(contrast(a.contrast, a.brightness * 60f), m)
        return m
    }

    /** Pure: auto levels from a 256-bin luminance histogram → (scale, offset) that stretch 1%..99% to 0..255. */
    fun autoLevels(hist: IntArray): Pair<Float, Float> {
        val total = hist.sum().coerceAtLeast(1)
        var acc = 0; var lo = 0; var hi = 255
        for (i in 0..255) { acc += hist[i]; if (acc >= total * 0.01) { lo = i; break } }
        acc = 0
        for (i in 255 downTo 0) { acc += hist[i]; if (acc >= total * 0.01) { hi = i; break } }
        if (hi - lo < 40) return 1f to 0f // flat image: leave it
        // don't overdo it: at most ×1.6, centred on the photo's own middle so both ends move evenly
        val k = (255f / (hi - lo)).coerceAtMost(1.6f)
        return k to (127.5f - k * (lo + hi) / 2f).coerceIn(-120f, 40f)
    }
}
