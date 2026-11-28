package com.almayemen.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.almayemen.camera.camera.CameraScreen
import com.almayemen.camera.camera.CameraViewModel
import com.almayemen.camera.compress.CompressScreen
import com.almayemen.camera.compress.CompressViewModel
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.editor.EditorScreen
import com.almayemen.camera.editor.EditorViewModel
import com.almayemen.camera.settings.SettingsScreen
import com.almayemen.camera.ui.AlmaTheme

sealed class Route {
    data object Camera : Route()
    data class Editor(val uri: Uri) : Route()
    data object Compress : Route()
    data object Settings : Route()
    data object Docs : Route()
    data object About : Route()
}

class MainActivity : ComponentActivity() {
    private val cameraVm: CameraViewModel by viewModels()
    private val compressVm: CompressViewModel by viewModels()
    private val docVm: com.almayemen.camera.docs.DocViewModel by viewModels()
    private var route by mutableStateOf<Route>(Route.Camera)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsRepo.init(this)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            AlmaTheme {
                var granted by remember { mutableStateOf(hasCamera()) }
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
                    granted = res[Manifest.permission.CAMERA] == true || hasCamera()
                }
                val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    cameraVm.onSettingsChanged(false)
                }
                val requestLocation = {
                    locLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                val pickToEdit = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                    if (uri != null) route = Route.Editor(uri)
                }
                val launchPick = { pickToEdit.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

                if (!granted && route == Route.Camera) {
                    PermissionScreen {
                        permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                    }
                } else when (val r = route) {
                    Route.Camera -> CameraScreen(
                        vm = cameraVm,
                        onOpenEditor = { route = Route.Editor(it) },
                        onOpenVideo = { openExternal(it, "video/*") },
                        onPickToEdit = launchPick,
                        onCompress = { route = Route.Compress },
                        onSettings = { route = Route.Settings },
                        onDocs = { route = Route.Docs },
                        requestLocation = requestLocation,
                    )
                    is Route.Editor -> {
                        BackHandler { route = Route.Camera }
                        val evm: EditorViewModel = viewModel(key = r.uri.toString())
                        EditorScreen(evm, r.uri, onOcr = { u ->
                            docVm.clear()
                            docVm.addImages(listOf(u))
                            docVm.ocr()
                            route = Route.Docs
                        }) { route = Route.Camera }
                    }
                    Route.Compress -> {
                        BackHandler { route = Route.Camera }
                        CompressScreen(compressVm) { route = Route.Camera }
                    }
                    Route.Settings -> SettingsScreen(
                        onBack = { rebind ->
                            route = Route.Camera
                            cameraVm.onSettingsChanged(rebind)
                        },
                        onAbout = { route = Route.About },
                        requestLocation = requestLocation,
                    )
                    Route.Docs -> {
                        BackHandler { route = Route.Camera }
                        com.almayemen.camera.docs.DocScreen(docVm) { route = Route.Camera }
                    }
                    Route.About -> {
                        BackHandler { route = Route.Settings }
                        com.almayemen.camera.settings.AboutScreen { route = Route.Settings }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val type = intent.type ?: ""
        when (intent.action) {
            Intent.ACTION_SEND, Intent.ACTION_EDIT -> {
                val uri = intent.streamUri() ?: intent.data ?: return
                if (type.startsWith("video")) {
                    compressVm.video = true
                    compressVm.add(listOf(uri), true)
                    route = Route.Compress
                } else route = Route.Editor(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = intent.streamUris()
                if (list.isNotEmpty()) {
                    val video = type.startsWith("video")
                    compressVm.video = video
                    compressVm.add(list, video)
                    route = Route.Compress
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamUri(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun Intent.streamUris(): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)) ?: emptyList()

    private fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun openExternal(uri: Uri, mime: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            route == Route.Camera && SettingsRepo.current.volumeShutter
        ) {
            if (event?.repeatCount == 0) cameraVm.shutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@androidx.compose.runtime.Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("📷 كاميرا الما", color = Color.White, fontSize = 28.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            "نحتاج إذن الكاميرا والميكروفون للتصوير وتسجيل الفيديو.\nكل المعالجة والذكاء الاصطناعي يتم على جهازك.",
            color = Color.LightGray, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("السماح") }
    }
}
