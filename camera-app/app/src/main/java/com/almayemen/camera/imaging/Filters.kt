package com.almayemen.camera.imaging

import android.graphics.ColorMatrix

class FilterPreset(val id: String, val name: String, val matrix: FloatArray, val swatch: Long)

data class Adjustments(
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val fade: Float = 0f,
    val vignette: Float = 0f,
) {
    val isNeutral: Boolean get() = this == Adjustments()
}

object Filters {
    val IDENTITY = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun saturation(s: Float) = ColorMatrix().apply { setSaturation(s) }
    fun scale(r: Float, g: Float, b: Float) = ColorMatrix().apply { setScale(r, g, b, 1f) }
    fun offset(r: Float, g: Float, b: Float) = ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, r,
            0f, 1f, 0f, 0f, g,
            0f, 0f, 1f, 0f, b,
            0f, 0f, 0f, 1f, 0f,
        )
    )

    fun contrast(c: Float): ColorMatrix {
        val t = 128f * (1f - c)
        return ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    }

    private val sepia = ColorMatrix(
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    )

    /** يطبق المصفوفات بالترتيب (الأولى أولاً) */
    fun chain(vararg ms: ColorMatrix): FloatArray {
        val out = ColorMatrix()
        ms.forEach { out.postConcat(it) }
        return out.array.copyOf()
    }

    val presets: List<FilterPreset> = listOf(
        FilterPreset("none", "الأصل", IDENTITY, 0xFF9E9E9E),
        FilterPreset("vivid", "حيوي", chain(saturation(1.45f), contrast(1.12f)), 0xFFE91E63),
        FilterPreset("pop", "بوب", chain(saturation(1.8f), contrast(1.2f)), 0xFFFF4081),
        FilterPreset("warm", "دافئ", chain(scale(1.08f, 1f, 0.88f), offset(10f, 4f, -6f), saturation(1.1f)), 0xFFFF9800),
        FilterPreset("golden", "ذهبي", chain(scale(1.12f, 1.02f, 0.8f), offset(8f, 4f, -10f), saturation(1.15f)), 0xFFFFC107),
        FilterPreset("desert", "صحراء", chain(scale(1.1f, 1f, 0.82f), offset(14f, 6f, -4f), contrast(1.08f)), 0xFFD7A86E),
        FilterPreset("cool", "بارد", chain(scale(0.9f, 1f, 1.1f), offset(-4f, 2f, 10f)), 0xFF03A9F4),
        FilterPreset("sea", "بحر", chain(scale(0.92f, 1.04f, 1.12f), saturation(1.25f)), 0xFF00BCD4),
        FilterPreset("cinema", "سينمائي", chain(contrast(1.15f), scale(1.06f, 0.98f, 0.92f), offset(-6f, 4f, 16f), saturation(1.05f)), 0xFF26A69A),
        FilterPreset("night", "ليلي", chain(scale(0.85f, 0.95f, 1.15f), contrast(1.1f), offset(-8f, 0f, 14f)), 0xFF3F51B5),
        FilterPreset("rose", "وردي", chain(scale(1.06f, 0.94f, 1.02f), offset(12f, 0f, 8f)), 0xFFF48FB1),
        FilterPreset("faded", "فيلم باهت", chain(contrast(0.82f), offset(18f, 16f, 14f), saturation(0.8f)), 0xFFBCAAA4),
        FilterPreset("matte", "مطفي", chain(contrast(0.88f), offset(12f, 12f, 12f), saturation(0.9f)), 0xFF8D6E63),
        FilterPreset("retro", "ريترو", chain(saturation(0.75f), scale(1.05f, 1f, 0.85f), offset(20f, 10f, 0f), contrast(0.9f)), 0xFFA1887F),
        FilterPreset("sepia", "عتيق", chain(sepia, contrast(1.05f)), 0xFF795548),
        FilterPreset("drama", "دراما", chain(contrast(1.35f), saturation(0.85f)), 0xFF607D8B),
        FilterPreset("bw", "أبيض وأسود", chain(saturation(0f), contrast(1.1f)), 0xFF757575),
        FilterPreset("noir", "نوار", chain(saturation(0f), contrast(1.45f), offset(-10f, -10f, -10f)), 0xFF212121),
    )

    fun byId(id: String): FilterPreset = presets.firstOrNull { it.id == id } ?: presets[0]

    fun adjustMatrix(a: Adjustments): ColorMatrix {
        val m = ColorMatrix()
        if (a.exposure != 0f) {
            val k = Math.pow(2.0, a.exposure * 1.5).toFloat()
            m.postConcat(scale(k, k, k))
        }
        if (a.brightness != 0f) m.postConcat(offset(a.brightness * 70f, a.brightness * 70f, a.brightness * 70f))
        if (a.contrast != 0f) m.postConcat(contrast(1f + a.contrast * 0.6f))
        if (a.saturation != 0f) m.postConcat(saturation(1f + a.saturation))
        if (a.warmth != 0f) {
            m.postConcat(scale(1f + 0.12f * a.warmth, 1f, 1f - 0.12f * a.warmth))
            m.postConcat(offset(10f * a.warmth, 0f, -10f * a.warmth))
        }
        if (a.tint != 0f) m.postConcat(scale(1f + 0.05f * a.tint, 1f - 0.1f * a.tint, 1f + 0.05f * a.tint))
        if (a.fade != 0f) {
            m.postConcat(contrast(1f - 0.3f * a.fade))
            m.postConcat(offset(30f * a.fade, 30f * a.fade, 30f * a.fade))
        }
        return m
    }

    fun combined(preset: FilterPreset, intensity: Float, adj: Adjustments = Adjustments()): FloatArray {
        val f = FloatArray(20) { i -> IDENTITY[i] + (preset.matrix[i] - IDENTITY[i]) * intensity }
        val m = ColorMatrix(f)
        if (!adj.isNeutral) m.postConcat(adjustMatrix(adj))
        return m.array.copyOf()
    }

    fun isIdentity(m: FloatArray?): Boolean {
        if (m == null) return true
        for (i in 0 until 20) if (kotlin.math.abs(m[i] - IDENTITY[i]) > 1e-4f) return false
        return true
    }

    /** تحويل مصفوفة أندرويد 4×5 إلى مصفوفة OpenGL 4×4 (عمودية) لفلاتر الفيديو */
    fun toGl4x4(m: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (row in 0..2) {
            for (col in 0..2) out[col * 4 + row] = m[row * 5 + col]
            // الإزاحة توضع في عمود ألفا (ألفا = 1)
            out[3 * 4 + row] = m[row * 5 + 3] + m[row * 5 + 4] / 255f
        }
        out[15] = 1f
        return out
    }
}
