package com.victorious.cam.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victorious.cam.R
import com.victorious.cam.camera.CameraLens
import com.victorious.cam.camera.CameraPermission
import com.victorious.cam.camera.CameraPermissionState
import com.victorious.cam.camera.CameraResolution
import com.victorious.cam.camera.CameraSettings
import com.victorious.cam.camera.PhoneCameraFeedSource
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.feed.ImageFeedSource
import com.victorious.cam.feed.ScreenRegionFeedSource
import com.victorious.cam.pipeline.FramePipeline
import com.victorious.cam.pipeline.PipCorner
import com.victorious.cam.scene.DecodedVideoFeedSource
import com.victorious.cam.scene.PipWindow
import com.victorious.cam.scene.ScaleMode
import com.victorious.cam.scene.SceneLayer
import com.victorious.cam.scene.TwoLayerSceneConfig
import com.victorious.cam.scene.TwoLayerSceneSource
import com.victorious.cam.screen.ScreenCaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What goes in the scene's second layer next to the phone camera. */
private enum class MediaLayer(val label: String) {
    NONE("Camera only"),
    IMAGE("Image"),
    VIDEO("Video (loops)"),
    SCREEN("Screen")
}

private const val OUT_W = FramePipeline.DEFAULT_WIDTH
private const val OUT_H = FramePipeline.DEFAULT_HEIGHT

/**
 * Phone camera as a feed source, alone or composited with media in a picture-in-picture
 * scene: camera = layer A, media = layer B of a [TwoLayerSceneSource].
 */
@Composable
fun PhoneCameraScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val permission = remember { CameraPermission(context) }
    var permState by remember { mutableStateOf(permission.state(context)) }

    val pipeline = remember { FramePipeline() }
    val camera = remember { PhoneCameraFeedSource(appContext) }
    val scene = remember {
        TwoLayerSceneSource(
            id = "camera_pip_scene",
            displayName = "Phone camera + media",
            description = "Phone camera and a media layer in picture-in-picture."
        ).also { it.bindPipeline(pipeline) }
    }

    var settings by remember { mutableStateOf(camera.settings) }
    var sceneConfig by remember { mutableStateOf(TwoLayerSceneConfig(window = PipWindow().snappedTo(PipCorner.BOTTOM_RIGHT, OUT_W, OUT_H))) }
    var mediaLayer by remember { mutableStateOf(MediaLayer.NONE) }
    var mediaUri by remember { mutableStateOf<Uri?>(null) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Idle") }
    var error by remember { mutableStateOf<String?>(null) }

    fun refreshStatus() {
        status = if (running) "${camera.statusLine()} | ${scene.statusLine()}" else camera.statusLine()
    }

    fun updateScene(cfg: TwoLayerSceneConfig) {
        sceneConfig = cfg
        scene.config = cfg
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permState = permission.state(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        pipeline.start()
        scene.config = sceneConfig
        onDispose {
            // The composition scope is cancelled on dispose; stop on a scope that outlives it.
            CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
                scene.stop()
                pipeline.stop()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        permission.markAsked()
        permState = permission.state(context)
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            mediaUri = uri
            mediaLayer = MediaLayer.IMAGE
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            mediaUri = uri
            mediaLayer = MediaLayer.VIDEO
        }
    }

    suspend fun startScene(media: FeedSource?) {
        camera.applySettings(settings)
        scene.setLayers(camera, media)
        scene.config = sceneConfig
        scene.start()
            .onSuccess { running = true; error = null }
            .onFailure { e -> running = false; error = e.message ?: "Could not start" }
        refreshStatus()
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            context.startForegroundService(Intent(context, ScreenCaptureService::class.java))
            val dm = context.resources.displayMetrics
            val screen = ScreenRegionFeedSource(appContext, 0, 0, dm.widthPixels, dm.heightPixels)
            screen.setProjectionResult(result.resultCode, result.data)
            scope.launch { startScene(screen) }
        } else {
            error = "Screen capture permission denied"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.phone_camera_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.capture_banner), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

        if (permState != CameraPermissionState.GRANTED) {
            PermissionCard(
                state = permState,
                onRequest = { permissionLauncher.launch(CameraPermission.PERMISSION) },
                onOpenSettings = { context.startActivity(permission.appSettingsIntent()) }
            )
        }

        // Preview: drag / pinch moves and resizes the window; tap focuses the camera.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val moved = sceneConfig.window
                            .movedBy(pan.x / w, pan.y / h, OUT_W, OUT_H)
                            .scaledBy(zoom, OUT_W, OUT_H)
                        updateScene(sceneConfig.copy(window = moved))
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val u = offset.x / size.width.toFloat().coerceAtLeast(1f)
                        val v = offset.y / size.height.toFloat().coerceAtLeast(1f)
                        val hit = scene.hitTest(u, v)
                        if (hit != null && hit.layer == SceneLayer.A) {
                            status = if (camera.focusAt(hit.x, hit.y)) "Focusing" else "Tap-to-focus not available"
                        }
                    }
                }
        ) {
            FeedPreview(pipeline = pipeline, label = if (running) "Starting camera" else "Camera off")
        }
        Text(status, style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !running,
                onClick = {
                    permState = permission.state(context)
                    if (permState != CameraPermissionState.GRANTED) {
                        error = "Grant camera permission first"
                        return@Button
                    }
                    error = null
                    when (mediaLayer) {
                        MediaLayer.SCREEN -> {
                            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            projectionLauncher.launch(mpm.createScreenCaptureIntent())
                        }
                        MediaLayer.IMAGE, MediaLayer.VIDEO -> {
                            val uri = mediaUri
                            if (uri == null) {
                                error = "Pick a file for the media layer first"
                            } else {
                                val media: FeedSource = if (mediaLayer == MediaLayer.IMAGE) {
                                    ImageFeedSource(appContext, uri.toString())
                                } else {
                                    DecodedVideoFeedSource(appContext, uri.toString(), loop = true, maxFps = settings.fps)
                                }
                                scope.launch { startScene(media) }
                            }
                        }
                        MediaLayer.NONE -> scope.launch { startScene(null) }
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Start") }
            Button(
                enabled = running,
                onClick = {
                    scope.launch {
                        scene.stop()
                        running = false
                        refreshStatus()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Stop") }
        }

        Text("Camera", style = MaterialTheme.typography.titleMedium)
        ChipRow {
            CameraLens.entries.forEach { lens ->
                FilterChip(
                    selected = settings.lens == lens,
                    onClick = {
                        settings = settings.copy(lens = lens)
                        scope.launch { camera.applySettings(settings).onFailure { error = it.message }; refreshStatus() }
                    },
                    label = { Text(lens.label) }
                )
            }
        }
        ChipRow {
            CameraResolution.entries.forEach { res ->
                FilterChip(
                    selected = settings.resolution == res,
                    onClick = {
                        settings = settings.copy(resolution = res)
                        scope.launch { camera.applySettings(settings).onFailure { error = it.message }; refreshStatus() }
                    },
                    label = { Text(res.label) }
                )
            }
        }
        ChipRow {
            CameraSettings.FPS_CHOICES.forEach { fps ->
                FilterChip(
                    selected = settings.fps == fps,
                    onClick = {
                        settings = settings.copy(fps = fps)
                        updateScene(sceneConfig.copy(fps = fps.coerceAtMost(30)))
                        scope.launch { camera.applySettings(settings).onFailure { error = it.message }; refreshStatus() }
                    },
                    label = { Text("${fps} fps") }
                )
            }
        }
        SwitchRow("Torch", settings.torch, enabled = !running || camera.hasFlash) { on ->
            settings = settings.copy(torch = on)
            scope.launch { camera.applySettings(settings); refreshStatus() }
        }
        SwitchRow("Mirror front camera", settings.mirrorFront) { on ->
            settings = settings.copy(mirrorFront = on)
            scope.launch { camera.applySettings(settings) }
        }
        Text("Tap the camera in the preview to focus.", style = MaterialTheme.typography.bodySmall)

        Text("Media layer", style = MaterialTheme.typography.titleMedium)
        ChipRow {
            MediaLayer.entries.forEach { m ->
                FilterChip(
                    selected = mediaLayer == m,
                    enabled = !running,
                    onClick = {
                        when (m) {
                            MediaLayer.IMAGE -> pickImage.launch(arrayOf("image/*"))
                            MediaLayer.VIDEO -> pickVideo.launch(arrayOf("video/*"))
                            else -> { mediaLayer = m; mediaUri = null }
                        }
                    },
                    label = { Text(m.label) }
                )
            }
        }
        mediaUri?.let { Text("Media: ${it.lastPathSegment ?: it}", style = MaterialTheme.typography.bodySmall) }
        if (running) Text("Stop to change the media layer.", style = MaterialTheme.typography.bodySmall)

        Text("Picture-in-picture", style = MaterialTheme.typography.titleMedium)
        ChipRow {
            FilterChip(
                selected = sceneConfig.windowLayer == SceneLayer.A,
                onClick = { updateScene(sceneConfig.copy(windowLayer = SceneLayer.A)) },
                label = { Text("Camera over media") }
            )
            FilterChip(
                selected = sceneConfig.windowLayer == SceneLayer.B,
                onClick = { updateScene(sceneConfig.copy(windowLayer = SceneLayer.B)) },
                label = { Text("Media over camera") }
            )
        }
        SwitchRow("Show window", sceneConfig.showWindow) { updateScene(sceneConfig.copy(showWindow = it)) }
        Text("Window size", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = sceneConfig.window.clamped(OUT_W, OUT_H).widthFraction,
            onValueChange = { updateScene(sceneConfig.copy(window = sceneConfig.window.withWidth(it, OUT_W, OUT_H))) },
            valueRange = PipWindow.MIN_WIDTH..PipWindow.MAX_WIDTH
        )
        ChipRow {
            PipWindow.ASPECT_CHOICES.forEach { (label, aspect) ->
                FilterChip(
                    selected = sceneConfig.window.aspect == aspect,
                    onClick = { updateScene(sceneConfig.copy(window = sceneConfig.window.withAspect(aspect, OUT_W, OUT_H))) },
                    label = { Text(label) }
                )
            }
        }
        ChipRow {
            listOf(
                PipCorner.TOP_LEFT to "Top left",
                PipCorner.TOP_RIGHT to "Top right",
                PipCorner.BOTTOM_LEFT to "Bottom left",
                PipCorner.BOTTOM_RIGHT to "Bottom right"
            ).forEach { (corner, label) ->
                OutlinedButton(onClick = {
                    updateScene(sceneConfig.copy(window = sceneConfig.window.snappedTo(corner, OUT_W, OUT_H)))
                }) { Text(label) }
            }
        }
        ChipRow {
            FilterChip(
                selected = sceneConfig.baseScale == ScaleMode.FIT,
                onClick = {
                    val next = if (sceneConfig.baseScale == ScaleMode.FIT) ScaleMode.FILL else ScaleMode.FIT
                    updateScene(sceneConfig.copy(baseScale = next))
                },
                label = { Text("Fit background (no crop)") }
            )
            FilterChip(
                selected = sceneConfig.border,
                onClick = { updateScene(sceneConfig.copy(border = !sceneConfig.border)) },
                label = { Text("Neon border") }
            )
        }
        Text(
            "Drag the window in the preview to move it, pinch to resize. While this screen runs, " +
                "\"Use current VictorCam feed frame\" and live-feed clips use this composite.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
private fun PermissionCard(state: CameraPermissionState, onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.phone_camera_permission_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(
                    if (state == CameraPermissionState.OPEN_SETTINGS) R.string.phone_camera_permission_blocked
                    else R.string.phone_camera_permission_body
                ),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state != CameraPermissionState.OPEN_SETTINGS) {
                    Button(onClick = onRequest) { Text(stringResource(R.string.phone_camera_permission_allow)) }
                } else {
                    Button(onClick = onOpenSettings) { Text(stringResource(R.string.phone_camera_permission_settings)) }
                    OutlinedButton(onClick = onRequest) { Text(stringResource(R.string.phone_camera_permission_ask_again)) }
                }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
