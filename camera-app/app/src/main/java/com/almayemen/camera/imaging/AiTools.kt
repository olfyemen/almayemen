package com.almayemen.camera.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.tasks.await

/** أدوات الذكاء الاصطناعي على الجهاز (ML Kit) - تعمل بدون إنترنت */
object AiTools {

    private val segmenter by lazy {
        Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.15f)
                .build()
        )
    }

    val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

    /** قناع الشخص (ألفا) بنفس مقاس الصورة */
    suspend fun personMask(b: Bitmap): Bitmap {
        val small = ImageTools.scaleToMax(b, 1024)
        val mask = segmenter.process(InputImage.fromBitmap(small, 0)).await()
        val buf = mask.buffer
        val w = mask.width
        val h = mask.height
        buf.rewind()
        val px = IntArray(w * h)
        for (i in 0 until w * h) {
            val c = buf.float
            // تنعيم الحواف قليلاً
            val a = (((c - 0.15f) / 0.7f).coerceIn(0f, 1f) * 255).toInt()
            px[i] = a shl 24
        }
        val m = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(m, b.width, b.height, true)
    }

    private fun cutout(b: Bitmap, mask: Bitmap): Bitmap {
        val fg = b.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(fg).drawBitmap(mask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        return fg
    }

    /** بورتريه: تمويه الخلفية خلف الشخص (Bokeh) */
    suspend fun portraitBlur(b: Bitmap, strength: Int = 18): Bitmap {
        val mask = personMask(b)
        val blurred = ImageTools.blur(b, strength)
        val out = blurred.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(cutout(b, mask), 0f, 0f, null)
        return out
    }

    /** بورتريه لوني: الشخص بالألوان والخلفية أبيض وأسود */
    suspend fun colorSplash(b: Bitmap): Bitmap {
        val mask = personMask(b)
        val gray = ImageTools.applyMatrix(b, Filters.chain(Filters.saturation(0f), Filters.contrast(1.1f)))
        val out = gray.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(cutout(b, mask), 0f, 0f, null)
        return out
    }

    /** إزالة الخلفية: شفافة أو بلون */
    suspend fun removeBackground(b: Bitmap, bgColor: Int? = null): Bitmap {
        val fg = cutout(b, personMask(b))
        return if (bgColor == null) fg else ImageTools.flattenOn(fg, bgColor)
    }

    /** تحليل المشهد واقتراح فلتر مناسب */
    suspend fun sceneLabels(b: Bitmap): List<Pair<String, Float>> {
        val labels = labeler.process(InputImage.fromBitmap(ImageTools.scaleToMax(b, 640), 0)).await()
        return labels.map { it.text to it.confidence }
    }

    data class Suggestion(val sceneAr: String, val filterId: String)

    private val sceneMap = listOf(
        listOf("Food", "Dish", "Cuisine", "Fast food", "Bread", "Cake", "Fruit") to Suggestion("طعام", "warm"),
        listOf("Sunset", "Sky", "Cloud") to Suggestion("سماء/غروب", "golden"),
        listOf("Beach", "Sea", "Lake", "River", "Pool", "Waterfall") to Suggestion("بحر وماء", "sea"),
        listOf("Plant", "Flower", "Tree", "Garden", "Grass", "Forest", "Leaf") to Suggestion("طبيعة", "vivid"),
        listOf("Desert", "Sand", "Rock", "Mountain", "Cliff") to Suggestion("صحراء وجبال", "desert"),
        listOf("Building", "Skyscraper", "Tower", "Bridge", "Car") to Suggestion("مدينة", "cinema"),
        listOf("Selfie", "Smile", "Person", "Beard", "Hair", "Eyelash", "Child") to Suggestion("أشخاص", "rose"),
        listOf("Night", "Darkness", "Fireworks", "Concert") to Suggestion("ليل", "night"),
        listOf("Snow", "Ice") to Suggestion("ثلج", "cool"),
        listOf("Paper", "Poster", "Text", "Document", "Receipt") to Suggestion("مستند", "drama"),
    )

    fun suggest(labels: List<Pair<String, Float>>): Suggestion? {
        for ((name, conf) in labels.sortedByDescending { it.second }) {
            if (conf < 0.6f) continue
            sceneMap.firstOrNull { (keys, _) -> keys.any { it.equals(name, true) } }?.let { return it.second }
        }
        return null
    }

    suspend fun maxSmile(b: Bitmap): Float {
        val faces = faceDetector.process(InputImage.fromBitmap(b, 0)).await()
        return faces.maxOfOrNull { it.smilingProbability ?: 0f } ?: -1f
    }
}
