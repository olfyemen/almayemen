package com.almayemen.camera.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.MediaActionSound
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Environment
import android.util.Size
import com.almayemen.camera.data.LocationHelper
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.data.StampBuilder
import com.almayemen.camera.data.VideoRes
import com.almayemen.camera.imaging.AiTools
import com.almayemen.camera.imaging.Filters
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.MediaSaver
import com.almayemen.camera.imaging.OverlayRenderer
import com.almayemen.camera.imaging.VideoJob
import com.almayemen.camera.imaging.VideoProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

enum class CamMode(val label: String) { PHOTO("صورة"), PORTRAIT("بورتريه"), VIDEO("فيديو") }
enum class FlashMode { OFF, AUTO, ON, TORCH }

class ExtOption(val mode: Int, val label: String)

@SuppressLint("UnsafeOptInUsageError")
@OptIn(ExperimentalCamera2Interop::class)
class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val main = Handler(Looper.getMainLooper())
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val sound = MediaActionSound()
    val location = LocationHelper(app)

    private var provider: ProcessCameraProvider? = null
    private var extensions: ExtensionsManager? = null
    private var owner: LifecycleOwner? = null
    private var previewView: PreviewView? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var orientationListener: OrientationEventListener? = null
    private var targetRotation = Surface.ROTATION_0

    // ===== الحالة =====
    var mode by mutableStateOf(CamMode.PHOTO); private set
    var pro by mutableStateOf(false); private set
    var front by mutableStateOf(false); private set
    var flash by mutableStateOf(FlashMode.OFF); private set
    var timerSec by mutableIntStateOf(0); private set
    var countdown by mutableIntStateOf(0); private set
    var extension by mutableIntStateOf(ExtensionMode.NONE); private set
    var availableExt by mutableStateOf<List<ExtOption>>(emptyList()); private set

    var zoom by mutableFloatStateOf(1f); private set
    var minZoom by mutableFloatStateOf(1f); private set
    var maxZoom by mutableFloatStateOf(1f); private set
    var evIndex by mutableIntStateOf(0); private set
    var evMin by mutableIntStateOf(0); private set
    var evMax by mutableIntStateOf(0); private set
    var evStep by mutableFloatStateOf(0.33f); private set

    // الوضع الاحترافي
    var manualSensor by mutableStateOf(false); private set
    var isoMin by mutableIntStateOf(100); private set
    var isoMax by mutableIntStateOf(3200); private set
    var expMin by mutableLongStateOf(100_000L); private set
    var expMax by mutableLongStateOf(500_000_000L); private set
    var minFocus by mutableFloatStateOf(0f); private set
    var isoManual by mutableStateOf(false); private set
    var iso by mutableIntStateOf(400); private set
    var shutterManual by mutableStateOf(false); private set
    var exposureNs by mutableLongStateOf(16_666_666L); private set
    var focusManual by mutableStateOf(false); private set
    var focusDist by mutableFloatStateOf(0f); private set
    var awb by mutableIntStateOf(CaptureRequest.CONTROL_AWB_MODE_AUTO); private set
    var noiseReduction by mutableStateOf(true); private set
    var edgeEnhance by mutableStateOf(true); private set
    var liveIso by mutableIntStateOf(0); private set
    var liveExposure by mutableLongStateOf(0L); private set
    var liveFocus by mutableFloatStateOf(0f); private set
    var showHistogram by mutableStateOf(true); private set
    var histogram by mutableStateOf<IntArray?>(null); private set

    // الفلاتر والذكاء
    var filterId by mutableStateOf("none"); private set
    var filterIntensity by mutableFloatStateOf(1f); private set
    var liveFrame by mutableStateOf<Bitmap?>(null); private set
    var smileShutter by mutableStateOf(false); private set
    var aiScene by mutableStateOf(false); private set
    var suggestion by mutableStateOf<AiTools.Suggestion?>(null); private set

    // التسجيل والحفظ
    var isRecording by mutableStateOf(false); private set
    var isPaused by mutableStateOf(false); private set
    var recordNanos by mutableLongStateOf(0L); private set
    var busyText by mutableStateOf<String?>(null); private set
    var busyProgress by mutableIntStateOf(-1); private set
    var lastThumb by mutableStateOf<Bitmap?>(null); private set
    var lastUri by mutableStateOf<Uri?>(null); private set
    var lastIsVideo by mutableStateOf(false); private set
    var flashTick by mutableIntStateOf(0); private set
    var focusPoint by mutableStateOf<Pair<Float, Float>?>(null); private set
    var focusTick by mutableIntStateOf(0); private set
    var uiRotation by mutableFloatStateOf(0f); private set

    var adj by mutableStateOf(com.almayemen.camera.imaging.Adjustments()); private set
    private val filterActive get() = filterId != "none" || !adj.isNeutral
    fun filterMatrix(): FloatArray = Filters.combined(Filters.byId(filterId), filterIntensity, adj)

    /** تطبيق وضع محفوظ (فلتر + ضبط + إعدادات PRO) */
    fun applyPreset(p: com.almayemen.camera.data.UserPreset) {
        val wasActive = filterActive
        filterId = p.filterId
        filterIntensity = p.intensity
        adj = p.adj
        if (p.hasPro) {
            if (p.iso > 0) { iso = p.iso; isoManual = true }
            if (p.shutterNs > 0) { exposureNs = p.shutterNs; shutterManual = true }
            awb = p.wb
            noiseReduction = p.noiseReduction
            edgeEnhance = p.edge
            evIndex = p.ev
            camera?.cameraControl?.setExposureCompensationIndex(p.ev)
            if (!pro) { pro = true; rebind(); return }
            applyPro()
        }
        if (wasActive != filterActive) rebind()
    }

    fun clearLook() {
        val wasActive = filterActive
        filterId = "none"; adj = com.almayemen.camera.imaging.Adjustments(); filterIntensity = 1f
        if (wasActive) rebind()
    }

    fun currentPreset(name: String) = com.almayemen.camera.data.UserPreset(
        name = name, filterId = filterId, intensity = filterIntensity, adj = adj,
        hasPro = pro, iso = if (isoManual) iso else 0, shutterNs = if (shutterManual) exposureNs else 0L,
        wb = awb, ev = evIndex, noiseReduction = noiseReduction, edge = edgeEnhance,
    )

    // ================= الربط =================
    fun attach(owner: LifecycleOwner, view: PreviewView) {
        this.owner = owner
        this.previewView = view
        if (SettingsRepo.current.stampLocation || SettingsRepo.current.geoTag) location.start()
        if (orientationListener == null) {
            orientationListener = object : OrientationEventListener(ctx) {
                override fun onOrientationChanged(o: Int) {
                    if (o == ORIENTATION_UNKNOWN) return
                    val rot = when (o) {
                        in 45..134 -> Surface.ROTATION_270
                        in 135..224 -> Surface.ROTATION_180
                        in 225..314 -> Surface.ROTATION_90
                        else -> Surface.ROTATION_0
                    }
                    if (rot != targetRotation) {
                        targetRotation = rot
                        imageCapture?.targetRotation = rot
                        videoCapture?.targetRotation = rot
                        uiRotation = when (rot) {
                            Surface.ROTATION_90 -> 90f
                            Surface.ROTATION_180 -> 180f
                            Surface.ROTATION_270 -> -90f
                            else -> 0f
                        }
                    }
                }
            }
        }
        orientationListener?.enable()
        val p = provider
        if (p != null) {
            bind()
            return
        }
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({
            provider = f.get()
            val ef = ExtensionsManager.getInstanceAsync(ctx, provider!!)
            ef.addListener({
                extensions = try { ef.get() } catch (e: Exception) { null }
                bind()
            }, ContextCompat.getMainExecutor(ctx))
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun detach() {
        recording?.stop()
        provider?.unbindAll()
        camera = null
        orientationListener?.disable()
        location.stop()
        owner = null
        previewView = null
    }

    private fun rebind() = main.post { bind() }

    private fun bind() {
        val p = provider ?: return
        val o = owner ?: return
        val view = previewView ?: return
        val s = SettingsRepo.current
        p.unbindAll()
        liveFrame = null
        histogram = null

        val baseSelector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (!safeHas(p, baseSelector)) {
            val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            if (safeHas(p, other)) { front = !front; bind() } else toast("لا توجد كاميرا")
            return
        }
        // الإضافات المتاحة (HDR، ليلي، ...) للعدسة الحالية
        val ext = extensions
        availableExt = if (ext != null) listOf(
            ExtOption(ExtensionMode.AUTO, "تلقائي ذكي"),
            ExtOption(ExtensionMode.HDR, "HDR"),
            ExtOption(ExtensionMode.NIGHT, "ليلي"),
            ExtOption(ExtensionMode.BOKEH, "عزل خلفية"),
            ExtOption(ExtensionMode.FACE_RETOUCH, "تنعيم الوجه"),
        ).filter { safe { ext.isExtensionAvailable(baseSelector, it.mode) } == true } else emptyList()
        if (availableExt.none { it.mode == extension }) extension = ExtensionMode.NONE

        val ratio = if (s.wideAspect) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
        val aspect = AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO)

        val previewBuilder = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspect).build())
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(captureCallback)
        val preview = previewBuilder.build()
        preview.setSurfaceProvider(view.surfaceProvider)

        val useCases = mutableListOf<UseCase>(preview)
        imageCapture = null
        videoCapture = null
        if (mode == CamMode.VIDEO) {
            val q = when (s.videoRes) {
                VideoRes.UHD -> Quality.UHD
                VideoRes.FHD -> Quality.FHD
                VideoRes.HD -> Quality.HD
                VideoRes.SD -> Quality.SD
            }
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                .setAspectRatio(ratio)
                .build()
            val vb = VideoCapture.Builder(recorder)
                .setTargetRotation(targetRotation)
            if (s.videoStabilize) vb.setVideoStabilizationEnabled(true)
            if (s.videoHdr) vb.setDynamicRange(DynamicRange.HLG_10_BIT)
            videoCapture = vb.build()
            useCases += videoCapture!!
        } else {
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(aspect)
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build()
                )
                .setTargetRotation(targetRotation)
                .setJpegQuality(100)
                .setFlashMode(
                    when (flash) {
                        FlashMode.ON -> ImageCapture.FLASH_MODE_ON
                        FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                        else -> ImageCapture.FLASH_MODE_OFF
                    }
                )
                .build()
            useCases += imageCapture!!
        }

        val useExt = mode == CamMode.PHOTO && !pro && extension != ExtensionMode.NONE && ext != null
        val selector = if (useExt) ext!!.getExtensionEnabledCameraSelector(baseSelector, extension) else baseSelector

        val needAnalysis = !useExt && (filterActive || smileShutter || aiScene || (pro && showHistogram))
        if (needAnalysis) {
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(aspect)
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                        )
                        .build()
                )
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor, ::analyze)
            useCases += analysis
        }

        camera = try {
            p.bindToLifecycle(o, selector, *useCases.toTypedArray())
        } catch (e: Exception) {
            Log.w("AlmaCam", "bind failed, retrying simpler", e)
            p.unbindAll()
            // محاولة أبسط: بدون تحليل وبدون تثبيت/HDR
            val simple = useCases.filter { it !is ImageAnalysis }.toMutableList()
            if (mode == CamMode.VIDEO) {
                val recorder = Recorder.Builder().setQualitySelector(
                    QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                ).build()
                videoCapture = VideoCapture.withOutput(recorder)
                simple.removeAll { it is VideoCapture<*> }
                simple += videoCapture!!
            }
            try {
                p.bindToLifecycle(o, baseSelector, *simple.toTypedArray())
            } catch (e2: Exception) {
                toast("تعذر تشغيل الكاميرا")
                null
            }
        }
        val cam = camera ?: return
        cam.cameraInfo.zoomState.removeObservers(o)
        cam.cameraInfo.zoomState.observe(o) { zs ->
            zoom = zs.zoomRatio
            minZoom = zs.minZoomRatio
            maxZoom = zs.maxZoomRatio
        }
        val es = cam.cameraInfo.exposureState
        evMin = es.exposureCompensationRange.lower
        evMax = es.exposureCompensationRange.upper
        evStep = es.exposureCompensationStep.toFloat()
        evIndex = es.exposureCompensationIndex

        val c2 = Camera2CameraInfo.from(cam.cameraInfo)
        c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let {
            isoMin = it.lower; isoMax = it.upper
        }
        c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let {
            expMin = it.lower; expMax = min(it.upper, 2_000_000_000L)
        }
        minFocus = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        manualSensor = c2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        iso = iso.coerceIn(isoMin, isoMax)
        exposureNs = exposureNs.coerceIn(expMin, expMax)
        if (flash == FlashMode.TORCH) cam.cameraControl.enableTorch(true)
        applyPro()
    }

    private fun safeHas(p: ProcessCameraProvider, sel: CameraSelector) = try { p.hasCamera(sel) } catch (e: Exception) { false }

    private inline fun <T> safe(f: () -> T): T? = try { f() } catch (e: Exception) { null }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        private var n = 0
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (++n % 8 != 0 || !pro) return
            val i = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val e = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val f = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            main.post { liveIso = i; liveExposure = e; liveFocus = f }
        }
    }

    private fun applyPro() {
        val cam = camera ?: return
        val b = CaptureRequestOptions.Builder()
        if (pro) {
            if (manualSensor && (isoManual || shutterManual)) {
                val useIso = if (isoManual) iso else (if (liveIso > 0) liveIso else iso)
                val useExp = if (shutterManual) exposureNs else (if (liveExposure > 0) liveExposure else exposureNs)
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, useIso)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, useExp)
            }
            if (focusManual && minFocus > 0f) {
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDist)
            }
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awb)
            b.setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE,
                if (noiseReduction) CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY else CaptureRequest.NOISE_REDUCTION_MODE_OFF
            )
            b.setCaptureRequestOption(
                CaptureRequest.EDGE_MODE,
                if (edgeEnhance) CaptureRequest.EDGE_MODE_HIGH_QUALITY else CaptureRequest.EDGE_MODE_OFF
            )
        }
        try {
            Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build())
        } catch (e: Exception) {
            Log.w("AlmaCam", "pro options", e)
        }
    }

    // ================= التحليل المباشر =================
    private var frameN = 0
    private var mlBusy = false
    private var lastSmileCheck = 0L
    private var lastSceneCheck = 0L
    private var lastSmileShot = 0L

    private fun analyze(image: ImageProxy) {
        try {
            val rot = image.imageInfo.rotationDegrees
            val raw = image.toBitmap()
            image.close()
            val m = Matrix().apply {
                postRotate(rot.toFloat())
                if (front) postScale(-1f, 1f)
            }
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, false)
            frameN++
            if (filterActive) main.post { liveFrame = bmp }
            if (pro && showHistogram && frameN % 3 == 0) {
                val h = ImageTools.lumaHistogram(bmp)
                main.post { histogram = h }
            }
            val now = System.currentTimeMillis()
            if (!mlBusy && smileShutter && mode != CamMode.VIDEO && now - lastSmileCheck > 350 && countdown == 0) {
                lastSmileCheck = now
                mlBusy = true
                viewModelScope.launch(Dispatchers.Default) {
                    try {
                        val smile = AiTools.maxSmile(bmp)
                        if (smile > 0.85f && System.currentTimeMillis() - lastSmileShot > 3000) {
                            lastSmileShot = System.currentTimeMillis()
                            withContext(Dispatchers.Main) { takePhoto(0) }
                        }
                    } catch (_: Exception) {
                    } finally {
                        mlBusy = false
                    }
                }
            } else if (!mlBusy && aiScene && now - lastSceneCheck > 1500) {
                lastSceneCheck = now
                mlBusy = true
                viewModelScope.launch(Dispatchers.Default) {
                    try {
                        val s = AiTools.suggest(AiTools.sceneLabels(bmp))
                        withContext(Dispatchers.Main) { suggestion = s }
                    } catch (_: Exception) {
                    } finally {
                        mlBusy = false
                    }
                }
            }
        } catch (e: Exception) {
            try { image.close() } catch (_: Exception) {}
        }
    }

    // ================= أوامر الواجهة =================
    fun setModeTo(m: CamMode) {
        if (isRecording || m == mode) return
        mode = m
        rebind()
    }

    fun togglePro() {
        pro = !pro
        rebind()
    }

    fun switchCamera() {
        if (isRecording) return
        front = !front
        focusManual = false
        rebind()
    }

    fun cycleFlash() {
        flash = when (flash) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.OFF
        }
        camera?.cameraControl?.enableTorch(flash == FlashMode.TORCH)
        imageCapture?.flashMode = when (flash) {
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    fun cycleTimer() {
        timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
    }

    fun selectExtension(m: Int) {
        extension = if (extension == m) ExtensionMode.NONE else m
        rebind()
    }

    fun setZoomRatio(r: Float) {
        camera?.cameraControl?.setZoomRatio(r.coerceIn(minZoom, maxZoom))
    }

    fun zoomBy(f: Float) = setZoomRatio(zoom * f)

    fun setEv(i: Int) {
        evIndex = i.coerceIn(evMin, evMax)
        camera?.cameraControl?.setExposureCompensationIndex(evIndex)
    }

    fun focusAt(x: Float, y: Float) {
        val view = previewView ?: return
        val cam = camera ?: return
        val pt = view.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        if (focusManual) { focusManual = false; applyPro() }
        cam.cameraControl.startFocusAndMetering(action)
        focusPoint = x to y
        focusTick++
    }

    fun setFilter(id: String) {
        val wasActive = filterActive
        filterId = id
        if (wasActive != filterActive) rebind()
    }

    fun updateFilterIntensity(v: Float) { filterIntensity = v }

    fun toggleSmile() {
        smileShutter = !smileShutter
        if (smileShutter) toast("ابتسم وسيتم التصوير تلقائياً 😊")
        rebind()
    }

    fun toggleAiScene() {
        aiScene = !aiScene
        if (!aiScene) suggestion = null
        rebind()
    }

    fun applySuggestion() {
        suggestion?.let { setFilter(it.filterId) }
        suggestion = null
    }

    fun toggleHistogram() { showHistogram = !showHistogram; rebind() }

    fun setIsoValue(v: Int, manual: Boolean = true) { iso = v.coerceIn(isoMin, isoMax); isoManual = manual; applyPro() }
    fun setIsoAuto() { isoManual = false; applyPro() }
    fun setShutterValue(ns: Long) { exposureNs = ns.coerceIn(expMin, expMax); shutterManual = true; applyPro() }
    fun setShutterAuto() { shutterManual = false; applyPro() }
    fun setFocusValue(d: Float) { focusDist = d.coerceIn(0f, minFocus); focusManual = true; applyPro() }
    fun setFocusAuto() { focusManual = false; applyPro() }
    fun setWb(mode: Int) { awb = mode; applyPro() }
    fun toggleNr() { noiseReduction = !noiseReduction; applyPro() }
    fun toggleEdge() { edgeEnhance = !edgeEnhance; applyPro() }

    fun onSettingsChanged(needRebind: Boolean) {
        val s = SettingsRepo.current
        if (s.stampLocation || s.geoTag) location.start() else location.stop()
        if (needRebind) rebind()
    }

    // ================= التصوير =================
    private var countdownJob: Job? = null

    fun shutter() {
        if (mode == CamMode.VIDEO) toggleRecording() else takePhoto(timerSec)
    }

    fun takePhoto(delaySec: Int) {
        if (countdown > 0) {
            countdownJob?.cancel(); countdown = 0; return
        }
        if (delaySec > 0) {
            countdownJob = viewModelScope.launch {
                for (i in delaySec downTo 1) {
                    countdown = i
                    delay(1000)
                }
                countdown = 0
                capture()
            }
        } else capture()
    }

    private fun capture() {
        val ic = imageCapture ?: return
        val s = SettingsRepo.current
        if (s.shutterSound) sound.play(MediaActionSound.SHUTTER_CLICK)
        flashTick++
        val isFront = front
        val currentMode = mode
        val matrix = filterMatrix()
        ic.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val rot = image.imageInfo.rotationDegrees
                val bmp = try { image.toBitmap() } catch (e: Exception) { null }
                image.close()
                if (bmp != null) processAndSave(bmp, rot, isFront, currentMode, matrix)
            }

            override fun onError(exception: ImageCaptureException) {
                toast("فشل التصوير: ${exception.message}")
            }
        })
    }

    private fun processAndSave(raw: Bitmap, rot: Int, isFront: Boolean, m: CamMode, matrix: FloatArray) {
        viewModelScope.launch(Dispatchers.Default) {
            withContext(Dispatchers.Main) { busyText = "جارٍ المعالجة…"; busyProgress = -1 }
            try {
                val s = SettingsRepo.current
                val time = System.currentTimeMillis()
                var b = ImageTools.rotate(raw, rot.toFloat(), flipH = isFront && s.mirrorFront)
                if (s.aiAutoEnhance) b = ImageTools.autoEnhance(b, 0.8f)
                if (m == CamMode.PORTRAIT) {
                    withContext(Dispatchers.Main) { busyText = "عزل الخلفية بالذكاء…" }
                    b = try { AiTools.portraitBlur(b) } catch (e: Exception) { b }
                }
                val loc = location.latest
                val lines = if (s.stampEnabled) StampBuilder.lines(s, time, loc) else emptyList()
                val out = ImageTools.render(b, matrix, 0f, s.cameraTexts, lines, s)
                val enc = MediaSaver.encode(ctx, out, s.photoOutput())
                MediaSaver.writeExif(enc, time, if (s.geoTag) loc else null)
                val uri = MediaSaver.publishImage(ctx, enc, MediaSaver.fileName("IMG"), time)
                val thumb = ImageTools.scaleToMax(out, 256)
                withContext(Dispatchers.Main) {
                    lastThumb = thumb
                    lastUri = uri
                    lastIsVideo = false
                    if (uri == null) toast("تعذر حفظ الصورة")
                }
            } catch (e: Throwable) {
                Log.e("AlmaCam", "save", e)
                withContext(Dispatchers.Main) { toast("خطأ في الحفظ: ${e.message}") }
            } finally {
                withContext(Dispatchers.Main) { busyText = null }
            }
        }
    }

    // ================= الفيديو =================
    private var pendingTemp: File? = null
    private var recordStart = 0L

    @SuppressLint("MissingPermission")
    fun toggleRecording() {
        val vc = videoCapture ?: return
        recording?.let {
            it.stop()
            recording = null
            return
        }
        val s = SettingsRepo.current
        val needPost = s.stampEnabled || s.cameraTexts.isNotEmpty() || filterActive || s.videoCompressAfter
        val audio = s.videoAudio && ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val name = MediaSaver.fileName("VID")
        val pending = if (needPost) {
            val f = MediaSaver.tempVideoFile(ctx)
            pendingTemp = f
            vc.output.prepareRecording(ctx, FileOutputOptions.Builder(f).build())
        } else {
            pendingTemp = null
            val cv = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + MediaSaver.ALBUM)
            }
            vc.output.prepareRecording(
                ctx,
                MediaStoreOutputOptions.Builder(ctx.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                    .setContentValues(cv).build()
            )
        }
        if (audio) pending.withAudioEnabled()
        val matrix = filterMatrix()
        val texts = s.cameraTexts
        recordStart = System.currentTimeMillis()
        val start = recordStart
        if (s.shutterSound) sound.play(MediaActionSound.START_VIDEO_RECORDING)
        recording = pending.start(ContextCompat.getMainExecutor(ctx)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> { isRecording = true; isPaused = false; recordNanos = 0 }
                is VideoRecordEvent.Status -> recordNanos = ev.recordingStats.recordedDurationNanos
                is VideoRecordEvent.Pause -> isPaused = true
                is VideoRecordEvent.Resume -> isPaused = false
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    isPaused = false
                    recording = null
                    if (SettingsRepo.current.shutterSound) sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
                    val ok = !ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ||
                        ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                        ev.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                    if (!ok) {
                        toast("فشل تسجيل الفيديو (${ev.error})")
                    } else {
                        val temp = pendingTemp
                        if (temp != null) postProcessVideo(temp, start, matrix, texts, name)
                        else {
                            lastUri = ev.outputResults.outputUri
                            lastIsVideo = true
                            loadVideoThumb(ev.outputResults.outputUri)
                        }
                    }
                }
            }
        }
    }

    fun togglePause() {
        val r = recording ?: return
        if (isPaused) r.resume() else r.pause()
    }

    private fun loadVideoThumb(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val t = try {
                ctx.contentResolver.loadThumbnail(uri, android.util.Size(256, 256), null)
            } catch (_: Exception) { null }
            withContext(Dispatchers.Main) { lastThumb = t }
        }
    }

    private fun postProcessVideo(
        temp: File, start: Long, matrix: FloatArray,
        texts: List<com.almayemen.camera.imaging.TextLayer>, name: String,
    ) {
        viewModelScope.launch {
            val s = SettingsRepo.current
            busyText = "معالجة الفيديو (ختم/فلتر/ضغط)…"
            busyProgress = 0
            val out = MediaSaver.tempVideoFile(ctx)
            val loc = location.latest
            val hasOverlay = s.stampEnabled || texts.isNotEmpty()
            val overlayFn: ((android.graphics.Canvas, Int, Int, Long) -> Unit)? = if (hasOverlay) {
                { c, w, h, t ->
                    val lines = if (s.stampEnabled) StampBuilder.lines(s, t, loc) else emptyList()
                    OverlayRenderer.drawAll(c, w.toFloat(), h.toFloat(), texts, lines, s)
                }
            } else null
            val job = VideoJob(
                hevc = true,
                bpp = if (s.videoCompressAfter) s.videoPreset.bpp else 0.16f,
                colorMatrix = if (Filters.isIdentity(matrix)) null else matrix,
                startTimeMs = start,
                overlay = overlayFn,
            )
            val ok = try {
                VideoProcessor.process(ctx, Uri.fromFile(temp), out, job) { busyProgress = it }
            } catch (e: Exception) {
                Log.e("AlmaCam", "video post", e); false
            }
            val src = if (ok) out else temp
            if (!ok) toast("تعذرت معالجة الفيديو، تم حفظ الأصلي")
            val uri = withContext(Dispatchers.IO) { MediaSaver.publishVideo(ctx, src, name, start) }
            temp.delete(); out.delete()
            busyText = null
            busyProgress = -1
            lastUri = uri
            lastIsVideo = true
            uri?.let { loadVideoThumb(it) }
        }
    }

    fun toast(msg: String) = main.post { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }

    override fun onCleared() {
        super.onCleared()
        recording?.stop()
        analysisExecutor.shutdown()
        location.stop()
        sound.release()
    }

    companion object {
        val shutterStops: List<Long> = listOf(
            1_000_000_000L / 8000, 1_000_000_000L / 4000, 1_000_000_000L / 2000, 1_000_000_000L / 1000,
            1_000_000_000L / 500, 1_000_000_000L / 250, 1_000_000_000L / 125, 1_000_000_000L / 60,
            1_000_000_000L / 30, 1_000_000_000L / 15, 1_000_000_000L / 8, 1_000_000_000L / 4,
            1_000_000_000L / 2, 1_000_000_000L, 2_000_000_000L,
        )

        fun shutterLabel(ns: Long): String {
            if (ns <= 0) return "--"
            return if (ns >= 500_000_000L) String.format(java.util.Locale.US, "%.1f\"", ns / 1e9)
            else "1/" + max(1L, Math.round(1e9 / ns))
        }
    }
}
