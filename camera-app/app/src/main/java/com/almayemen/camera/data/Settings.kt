package com.almayemen.camera.data

import android.content.Context
import android.content.SharedPreferences
import com.almayemen.camera.imaging.TextLayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class StampPos(val label: String) {
    BOTTOM_RIGHT("أسفل يمين"),
    BOTTOM_LEFT("أسفل يسار"),
    BOTTOM_CENTER("أسفل وسط"),
    TOP_RIGHT("أعلى يمين"),
    TOP_LEFT("أعلى يسار"),
}

enum class StampStyle(val label: String) {
    CLASSIC("فيلم كلاسيكي"),
    MODERN("بطاقة عصرية"),
    MINIMAL("بسيط"),
}

enum class DateFmt(val label: String, val pattern: String, val arabicNames: Boolean = false) {
    YMD_HM("2026/11/28 14:30", "yyyy/MM/dd HH:mm"),
    DMY_HM("28/11/2026 14:30", "dd/MM/yyyy HH:mm"),
    DMY_HMS("28-11-2026 14:30:05", "dd-MM-yyyy HH:mm:ss"),
    DMY_12("28/11/2026 02:30 م", "dd/MM/yyyy hh:mm a", true),
    FILM("'26 11 28", "''yy MM dd"),
    LONG_AR("السبت 28 نوفمبر 2026", "EEEE d MMMM yyyy  HH:mm", true),
    DATE_ONLY("2026/11/28", "yyyy/MM/dd"),
}

enum class ImgFormat(val label: String, val ext: String, val mime: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    WEBP("WebP", "webp", "image/webp"),
    HEIC("HEIC الأصغر", "heic", "image/heic"),
    PNG("PNG بلا فقد", "png", "image/png"),
}

enum class VideoRes(val label: String) { UHD("4K"), FHD("1080p"), HD("720p"), SD("480p") }

/** مستوى حجم الفيديو: عدد البتات لكل بكسل في الإطار (للترميز H.265) */
enum class SizePreset(val label: String, val bpp: Float) {
    BEST("أفضل جودة", 0.11f),
    BALANCED("متوازن", 0.07f),
    SMALL("حجم صغير", 0.045f),
    TINY("أصغر حجم", 0.028f),
}

data class ImageOutput(
    val format: ImgFormat = ImgFormat.JPEG,
    val quality: Int = 92,
    val maxDim: Int = 0,
    val targetKb: Int = 0,
    val keepMeta: Boolean = true,
)

data class AppSettings(
    // الختم
    val stampEnabled: Boolean = false,
    val stampFormat: DateFmt = DateFmt.YMD_HM,
    val stampHijri: Boolean = false,
    val stampLocation: Boolean = false,
    val stampCoords: Boolean = true,
    val stampCustom: String = "",
    val stampPos: StampPos = StampPos.BOTTOM_RIGHT,
    val stampStyle: StampStyle = StampStyle.CLASSIC,
    val stampColor: Int = 0xFFFF8F00.toInt(),
    val stampSize: Float = 0.038f,
    // النصوص على الكاميرا
    val cameraTexts: List<TextLayer> = emptyList(),
    // الصور
    val photoFormat: ImgFormat = ImgFormat.JPEG,
    val photoQuality: Int = 92,
    val photoMaxDim: Int = 0,
    val photoTargetKb: Int = 0,
    val geoTag: Boolean = false,
    val mirrorFront: Boolean = true,
    val aiAutoEnhance: Boolean = false,
    /** صور أقل من 1 ميجا بجودة عالية */
    val under1Mb: Boolean = false,
    // الفيديو
    val videoRes: VideoRes = VideoRes.FHD,
    val videoAudio: Boolean = true,
    val videoStabilize: Boolean = true,
    val videoHdr: Boolean = false,
    val videoCompressAfter: Boolean = false,
    val videoPreset: SizePreset = SizePreset.BALANCED,
    // عامة
    val grid: Boolean = false,
    val level: Boolean = true,
    val shutterSound: Boolean = true,
    val volumeShutter: Boolean = true,
    val wideAspect: Boolean = false,
    // الأوضاع المحفوظة
    val presets: List<UserPreset> = UserPreset.builtIn,
    // حول
    val aboutName: String = "م/ ماهر العلفي",
    val aboutPhone: String = "00967777408089",
    val aboutNote: String = "تصميم وبرمجة · لوجه الله",
    val dedication: String = DEFAULT_DEDICATION,
    val ocrLang: String = "ara+eng",
) {
    fun photoOutput() = if (under1Mb) ImageOutput(ImgFormat.HEIC, 92, 4000, 960, true)
    else ImageOutput(photoFormat, photoQuality, photoMaxDim, photoTargetKb, true)

    fun toJson(): String = JSONObject().apply {
        put("stampEnabled", stampEnabled); put("stampFormat", stampFormat.name)
        put("stampHijri", stampHijri); put("stampLocation", stampLocation)
        put("stampCoords", stampCoords); put("stampCustom", stampCustom)
        put("stampPos", stampPos.name); put("stampStyle", stampStyle.name)
        put("stampColor", stampColor); put("stampSize", stampSize.toDouble())
        put("cameraTexts", JSONArray().apply { cameraTexts.forEach { put(it.toJson()) } })
        put("photoFormat", photoFormat.name); put("photoQuality", photoQuality)
        put("photoMaxDim", photoMaxDim); put("photoTargetKb", photoTargetKb)
        put("geoTag", geoTag); put("mirrorFront", mirrorFront); put("aiAutoEnhance", aiAutoEnhance); put("under1Mb", under1Mb)
        put("videoRes", videoRes.name); put("videoAudio", videoAudio)
        put("videoStabilize", videoStabilize); put("videoHdr", videoHdr)
        put("videoCompressAfter", videoCompressAfter); put("videoPreset", videoPreset.name)
        put("grid", grid); put("level", level); put("shutterSound", shutterSound)
        put("volumeShutter", volumeShutter); put("wideAspect", wideAspect)
        put("presets", JSONArray().apply { presets.forEach { put(it.toJson()) } })
        put("aboutName", aboutName); put("aboutPhone", aboutPhone); put("aboutNote", aboutNote)
        put("dedication", dedication); put("ocrLang", ocrLang)
    }.toString()

    companion object {
        private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, def: E): E =
            optString(key, def.name).let { n -> enumValues<E>().firstOrNull { it.name == n } ?: def }

        fun fromJson(s: String?): AppSettings {
            if (s.isNullOrBlank()) return AppSettings()
            return try {
                val o = JSONObject(s)
                val d = AppSettings()
                val texts = o.optJSONArray("cameraTexts")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { TextLayer.fromJson(it) } }
                } ?: emptyList()
                AppSettings(
                    stampEnabled = o.optBoolean("stampEnabled", d.stampEnabled),
                    stampFormat = o.enum("stampFormat", d.stampFormat),
                    stampHijri = o.optBoolean("stampHijri", d.stampHijri),
                    stampLocation = o.optBoolean("stampLocation", d.stampLocation),
                    stampCoords = o.optBoolean("stampCoords", d.stampCoords),
                    stampCustom = o.optString("stampCustom", d.stampCustom),
                    stampPos = o.enum("stampPos", d.stampPos),
                    stampStyle = o.enum("stampStyle", d.stampStyle),
                    stampColor = o.optInt("stampColor", d.stampColor),
                    stampSize = o.optDouble("stampSize", d.stampSize.toDouble()).toFloat(),
                    cameraTexts = texts,
                    photoFormat = o.enum("photoFormat", d.photoFormat),
                    photoQuality = o.optInt("photoQuality", d.photoQuality),
                    photoMaxDim = o.optInt("photoMaxDim", d.photoMaxDim),
                    photoTargetKb = o.optInt("photoTargetKb", d.photoTargetKb),
                    geoTag = o.optBoolean("geoTag", d.geoTag),
                    mirrorFront = o.optBoolean("mirrorFront", d.mirrorFront),
                    aiAutoEnhance = o.optBoolean("aiAutoEnhance", d.aiAutoEnhance),
                    under1Mb = o.optBoolean("under1Mb", d.under1Mb),
                    videoRes = o.enum("videoRes", d.videoRes),
                    videoAudio = o.optBoolean("videoAudio", d.videoAudio),
                    videoStabilize = o.optBoolean("videoStabilize", d.videoStabilize),
                    videoHdr = o.optBoolean("videoHdr", d.videoHdr),
                    videoCompressAfter = o.optBoolean("videoCompressAfter", d.videoCompressAfter),
                    videoPreset = o.enum("videoPreset", d.videoPreset),
                    grid = o.optBoolean("grid", d.grid),
                    level = o.optBoolean("level", d.level),
                    shutterSound = o.optBoolean("shutterSound", d.shutterSound),
                    volumeShutter = o.optBoolean("volumeShutter", d.volumeShutter),
                    wideAspect = o.optBoolean("wideAspect", d.wideAspect),
                    presets = o.optJSONArray("presets")?.let { arr ->
                        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { UserPreset.fromJson(it) } }
                    } ?: d.presets,
                    aboutName = o.optString("aboutName", d.aboutName),
                    aboutPhone = o.optString("aboutPhone", d.aboutPhone),
                    aboutNote = o.optString("aboutNote", d.aboutNote),
                    dedication = o.optString("dedication", d.dedication),
                    ocrLang = o.optString("ocrLang", d.ocrLang),
                )
            } catch (e: Exception) {
                AppSettings()
            }
        }
    }
}

object SettingsRepo {
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> get() = _state
    val current: AppSettings get() = _state.value

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("alma_camera", Context.MODE_PRIVATE)
        _state.value = AppSettings.fromJson(prefs.getString("settings", null))
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        _state.value = next
        if (::prefs.isInitialized) prefs.edit().putString("settings", next.toJson()).apply()
    }
}
