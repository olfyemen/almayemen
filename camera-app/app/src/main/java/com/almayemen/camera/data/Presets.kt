package com.almayemen.camera.data

import com.almayemen.camera.imaging.Adjustments
import org.json.JSONObject

/** وضع محفوظ للضبط: فلتر + ضبطات الألوان + (اختياري) إعدادات الوضع الاحترافي */
data class UserPreset(
    val id: Long = System.currentTimeMillis(),
    val name: String,
    val filterId: String = "none",
    val intensity: Float = 1f,
    val adj: Adjustments = Adjustments(),
    val hasPro: Boolean = false,
    val iso: Int = 0,
    val shutterNs: Long = 0L,
    val wb: Int = 1,
    val ev: Int = 0,
    val noiseReduction: Boolean = true,
    val edge: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("filterId", filterId); put("intensity", intensity.toDouble())
        put("adj", adjToJson(adj)); put("hasPro", hasPro); put("iso", iso); put("shutterNs", shutterNs)
        put("wb", wb); put("ev", ev); put("nr", noiseReduction); put("edge", edge)
    }

    val summary: String
        get() = buildList {
            if (filterId != "none") add("فلتر")
            if (!adj.isNeutral) add("ضبط")
            if (hasPro) add("PRO")
        }.joinToString(" + ").ifEmpty { "أصلي" }

    companion object {
        fun fromJson(o: JSONObject) = UserPreset(
            id = o.optLong("id"),
            name = o.optString("name", "وضع"),
            filterId = o.optString("filterId", "none"),
            intensity = o.optDouble("intensity", 1.0).toFloat(),
            adj = o.optJSONObject("adj")?.let { adjFromJson(it) } ?: Adjustments(),
            hasPro = o.optBoolean("hasPro", false),
            iso = o.optInt("iso", 0),
            shutterNs = o.optLong("shutterNs", 0L),
            wb = o.optInt("wb", 1),
            ev = o.optInt("ev", 0),
            noiseReduction = o.optBoolean("nr", true),
            edge = o.optBoolean("edge", true),
        )

        fun adjToJson(a: Adjustments) = JSONObject().apply {
            put("exposure", a.exposure.toDouble()); put("brightness", a.brightness.toDouble())
            put("contrast", a.contrast.toDouble()); put("saturation", a.saturation.toDouble())
            put("warmth", a.warmth.toDouble()); put("tint", a.tint.toDouble())
            put("fade", a.fade.toDouble()); put("vignette", a.vignette.toDouble())
        }

        fun adjFromJson(o: JSONObject) = Adjustments(
            exposure = o.optDouble("exposure", 0.0).toFloat(),
            brightness = o.optDouble("brightness", 0.0).toFloat(),
            contrast = o.optDouble("contrast", 0.0).toFloat(),
            saturation = o.optDouble("saturation", 0.0).toFloat(),
            warmth = o.optDouble("warmth", 0.0).toFloat(),
            tint = o.optDouble("tint", 0.0).toFloat(),
            fade = o.optDouble("fade", 0.0).toFloat(),
            vignette = o.optDouble("vignette", 0.0).toFloat(),
        )

        /** أوضاع جاهزة كبداية */
        val builtIn = listOf(
            UserPreset(1, "☀️ نهار مشرق", "vivid", 0.7f, Adjustments(contrast = 0.15f, saturation = 0.1f)),
            UserPreset(2, "🍽 طعام شهي", "warm", 0.8f, Adjustments(exposure = 0.1f, saturation = 0.2f)),
            UserPreset(3, "👤 بورتريه ناعم", "rose", 0.5f, Adjustments(contrast = -0.1f, warmth = 0.2f, vignette = 0.3f)),
            UserPreset(4, "🎬 سينمائي", "cinema", 1f, Adjustments(fade = 0.15f, vignette = 0.45f)),
            UserPreset(5, "📄 مستند واضح", "drama", 0.6f, Adjustments(exposure = 0.2f, contrast = 0.4f, saturation = -0.5f)),
        )
    }
}

const val DEFAULT_DEDICATION = """إهداء

إلى الصندوق الاجتماعي للتنمية…
إلى من حمل همّ الإنسان اليمني في القرى والمدن والجبال والسواحل،
فبنى المدارس ورمّم الطرق، وأوصل الماء، ومدّ يد العون للأسر الأشد احتياجاً،
وفتح أبواب العمل والتدريب أمام الشباب، وزرع في النفوس أن التنمية تبدأ من المجتمع نفسه.

نهدي هذا العمل المتواضع عرفاناً وتقديراً لكل من عمل في الصندوق بإخلاص وصمت،
ولكل يدٍ صنعت أثراً طيباً في هذا الوطن،
راجين أن يكون هذا التطبيق أداة نافعة توثّق بالصورة والتاريخ والموقع
ما يُنجَز على الأرض من مشاريع تخدم الناس.

عاشت اليمن… «نبدأ من حيث انتهى الآخرون»"""
