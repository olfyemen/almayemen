package com.almayemen.camera.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoInfo(
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationMs: Long,
    val bitrate: Int,
    val fps: Float,
    val dateMs: Long?,
) {
    val displayW get() = if (rotation % 180 != 0) height else width
    val displayH get() = if (rotation % 180 != 0) width else height
}

data class VideoJob(
    val hevc: Boolean = true,
    /** الضلع الأقصر المطلوب (0 = كما هو) */
    val shortSide: Int = 0,
    /** بتات لكل بكسل لكل إطار (0 = تلقائي) */
    val bpp: Float = 0.07f,
    /** حجم مستهدف بالميجابايت (يتقدم على bpp) */
    val targetMb: Float = 0f,
    val fps: Int = 0,
    val removeAudio: Boolean = false,
    val colorMatrix: FloatArray? = null,
    /** رسم الطبقات: (canvas, w, h, وقت الإطار بالمللي ثانية) */
    val overlay: ((Canvas, Int, Int, Long) -> Unit)? = null,
    /** وقت بداية الفيديو الحقيقي (للختم المتحرك) */
    val startTimeMs: Long = System.currentTimeMillis(),
)

/** طبقة ختم تتحدث كل ثانية (ساعة حية داخل الفيديو) */
@OptIn(UnstableApi::class)
private class TickingOverlay(
    private val w: Int,
    private val h: Int,
    private val startMs: Long,
    private val draw: (Canvas, Int, Int, Long) -> Unit,
) : BitmapOverlay() {
    private val buffers = arrayOf(
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888),
    )
    private var lastSec = Long.MIN_VALUE
    private var idx = 0

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val sec = presentationTimeUs / 1_000_000L
        if (sec != lastSec) {
            lastSec = sec
            idx = 1 - idx
            val b = buffers[idx]
            b.eraseColor(0)
            draw(Canvas(b), w, h, startMs + sec * 1000L)
        }
        return buffers[idx]
    }
}

object VideoProcessor {

    fun hasEncoder(mime: String): Boolean = try {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
    } catch (_: Exception) {
        false
    }

    fun probe(ctx: Context, uri: Uri): VideoInfo? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            fun i(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
            val date = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let { parseDate(it) }
            val fps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull() ?: 30f
            VideoInfo(
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                i(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                i(MediaMetadataRetriever.METADATA_KEY_BITRATE),
                if (fps in 1f..240f) fps else 30f,
                date,
            )
        } catch (_: Exception) {
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun parseDate(s: String): Long? {
        for (p in listOf("yyyyMMdd'T'HHmmss.SSS'Z'", "yyyyMMdd'T'HHmmss'Z'", "yyyyMMdd'T'HHmmss")) {
            try {
                val f = SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                val d = f.parse(s)
                if (d != null && d.time > 0) return d.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun even(v: Int) = max(2, v - v % 2)

    /** تقدير الحجم الناتج بالبايت */
    fun estimateBytes(info: VideoInfo, job: VideoJob): Long {
        val bitrate = targetBitrate(info, job)
        val audio = if (job.removeAudio) 0 else 128_000
        return ((bitrate + audio).toLong() * info.durationMs / 8000L)
    }

    private fun outSize(info: VideoInfo, job: VideoJob): Pair<Int, Int> {
        val dw = info.displayW
        val dh = info.displayH
        val short = min(dw, dh)
        return if (job.shortSide in 1 until short) {
            val s = job.shortSide.toFloat() / short
            even((dw * s).roundToInt()) to even((dh * s).roundToInt())
        } else even(dw) to even(dh)
    }

    private fun targetBitrate(info: VideoInfo, job: VideoJob): Int {
        if (job.targetMb > 0f && info.durationMs > 0) {
            val total = job.targetMb * 8f * 1024f * 1024f / (info.durationMs / 1000f)
            val audio = if (job.removeAudio) 0f else 128_000f
            return max(120_000f, total - audio).toInt()
        }
        val (w, h) = outSize(info, job)
        val fps = if (job.fps > 0) min(job.fps.toFloat(), info.fps) else info.fps
        val codecFactor = if (job.hevc) 1f else 1.45f
        var br = (w.toFloat() * h * fps * job.bpp * codecFactor).toInt()
        if (info.bitrate > 0) br = min(br, info.bitrate)
        return max(150_000, br)
    }

    @OptIn(UnstableApi::class)
    suspend fun process(
        ctx: Context,
        input: Uri,
        outFile: File,
        job: VideoJob,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.Main) {
        val info = probe(ctx, input) ?: return@withContext false
        val (ow, oh) = outSize(info, job)
        val useHevc = job.hevc && hasEncoder(MimeTypes.VIDEO_H265)
        val bitrate = targetBitrate(info, job.copy(hevc = useHevc))

        val effects = mutableListOf<Effect>()
        if (job.fps > 0 && job.fps < info.fps - 1) {
            effects += FrameDropEffect.createDefaultFrameDropEffect(job.fps.toFloat())
        }
        if (ow != even(info.displayW) || oh != even(info.displayH)) {
            effects += Presentation.createForWidthAndHeight(ow, oh, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        job.colorMatrix?.takeIf { !Filters.isIdentity(it) }?.let { m ->
            val gl = Filters.toGl4x4(m)
            effects += RgbMatrix { _, _ -> gl }
        }
        job.overlay?.let { draw ->
            val ov: TextureOverlay = TickingOverlay(ow, oh, job.startTimeMs, draw)
            effects += OverlayEffect(ImmutableList.of(ov))
        }

        val item = EditedMediaItem.Builder(MediaItem.fromUri(input))
            .setRemoveAudio(job.removeAudio)
            .setEffects(Effects(emptyList(), effects))
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .setEnableFallback(true)
            .build()

        coroutineScope {
            var transformer: Transformer? = null
            val progressJob = launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(300)
                    val t = transformer ?: continue
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                }
            }
            try {
                suspendCancellableCoroutine<Boolean> { cont ->
                    val t = Transformer.Builder(ctx)
                        .setVideoMimeType(if (useHevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                        .setEncoderFactory(encoderFactory)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(true)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                android.util.Log.e("AlmaVideo", "export failed", exportException)
                                if (cont.isActive) cont.resume(false)
                            }
                        })
                        .build()
                    transformer = t
                    cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { t.cancel() } }
                    t.start(item, outFile.absolutePath)
                }
            } finally {
                progressJob.cancel()
            }
        }
    }
}
