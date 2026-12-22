package com.victorious.cam.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.victorious.cam.R
import com.victorious.cam.capture.LiveFeed
import com.victorious.cam.scene.CornerAnchor
import com.victorious.cam.scene.OverlayLayer
import com.victorious.cam.scene.OverlayLayerKind
import com.victorious.cam.scene.SceneColors
import com.victorious.cam.scene.SceneComposerController
import com.victorious.cam.scene.StandbyScene
import com.victorious.cam.scene.StandbyTemplate
import kotlinx.coroutines.delay
import java.util.Locale

private val ScBg = Color(0xFF0B0F1A)
private val ScCard = Color(0xFF12182B)
private val ScCyan = Color(0xFF00E5FF)
private val ScMagenta = Color(0xFFFF2BD6)
private val ScMuted = Color(0xFF94A3B8)

@Composable
fun SceneComposerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val controller = remember { SceneComposerController.get(context) }
    val scene by controller.scene.collectAsState()

    var selectedLayerId by remember { mutableStateOf<String?>(null) }
    var previewTick by remember { mutableLongStateOf(0L) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val orderedLayers = remember(scene.layers) { scene.orderedLayers() }
    val selectedLayer = remember(orderedLayers, selectedLayerId) {
        orderedLayers.firstOrNull { it.id == selectedLayerId } ?: orderedLayers.lastOrNull()
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetId = selectedLayer?.id ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Best-effort persistable grant
            }
            controller.updateLayer(targetId) { it.copy(imageUri = uri.toString()) }
        }
    }

    // Periodic 1s tick for live clock watermarks and stand-by countdowns
    LaunchedEffect(scene.standby.template, scene.layers) {
        while (true) {
            delay(1000L)
            previewTick += 1L
        }
    }

    // Re-render preview bitmap whenever scene or tick updates
    LaunchedEffect(scene, previewTick) {
        val liveSnap = try {
            LiveFeed.registry.snapshot()
        } catch (_: Throwable) {
            null
        }
        val rendered = controller.processor.renderPreview(
            width = 640,
            height = 360,
            base = liveSnap
        )
        if (liveSnap != null && !liveSnap.isRecycled) liveSnap.recycle()
        val old = previewBitmap
        previewBitmap = rendered
        if (old != null && old !== rendered && !old.isRecycled) old.recycle()
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.takeIf { !it.isRecycled }?.recycle()
            previewBitmap = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScBg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text(stringResource(R.string.scene_composer_back), color = ScCyan)
            }
            Text(
                text = stringResource(R.string.scene_composer_title),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = {
                selectedLayerId = null
                controller.resetDefaults()
            }) {
                Text(stringResource(R.string.scene_composer_reset), color = ScMagenta)
            }
        }

        Text(
            text = stringResource(R.string.scene_composer_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = ScMuted
        )

        // Interactive Preview Card
        Card(
            colors = CardDefaults.cardColors(containerColor = ScCard),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(listOf(ScCyan, ScMagenta)),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scene_composer_preview_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    val badgeColor = if (scene.standby.isStandbyActive) ScMagenta else ScCyan
                    val badgeText = if (scene.standby.isStandbyActive) {
                        stringResource(R.string.scene_composer_status_standby)
                    } else {
                        stringResource(R.string.scene_composer_status_live)
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ScBg)
                        .onSizeChanged { previewBoxSize = it }
                        .pointerInput(selectedLayer?.id, scene.standby.isStandbyActive, previewBoxSize) {
                            if (scene.standby.isStandbyActive) return@pointerInput
                            val targetId = selectedLayer?.id ?: return@pointerInput
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val w = previewBoxSize.width.toFloat().coerceAtLeast(1f)
                                val h = previewBoxSize.height.toFloat().coerceAtLeast(1f)
                                controller.updateLayer(targetId) { layer ->
                                    val (baseX, baseY) = layer.resolvedAnchor()
                                    val nx = (baseX + dragAmount.x / w).coerceIn(0f, 1f)
                                    val ny = (baseY + dragAmount.y / h).coerceIn(0f, 1f)
                                    layer.copy(
                                        x = nx,
                                        y = ny,
                                        corner = if (layer.kind == OverlayLayerKind.CLOCK_WATERMARK) {
                                            CornerAnchor.CUSTOM
                                        } else {
                                            layer.corner
                                        }
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBitmap
                    if (bmp != null && !bmp.isRecycled) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.scene_composer_preview_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.scene_composer_preview_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = ScMuted
                )
            }
        }

        // One-Tap Stand-by Strip
        StandbySection(
            standby = scene.standby,
            onSelectTemplate = { controller.activateStandby(it) },
            onUpdateStandby = { controller.updateStandby(it) }
        )

        // Overlay Layers List & Controls
        Card(
            colors = CardDefaults.cardColors(containerColor = ScCard),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scene_composer_layers_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.scene_composer_overlays_enabled),
                            style = MaterialTheme.typography.labelSmall,
                            color = ScMuted
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = scene.enabled,
                            onCheckedChange = { controller.setOverlaysEnabled(it) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = {
                        selectedLayerId = controller.addTextBanner()
                    }) {
                        Text(stringResource(R.string.scene_composer_add_banner), color = ScCyan)
                    }
                    OutlinedButton(onClick = {
                        selectedLayerId = controller.addClockWatermark()
                    }) {
                        Text(stringResource(R.string.scene_composer_add_clock), color = ScCyan)
                    }
                    OutlinedButton(onClick = {
                        selectedLayerId = controller.addImageBadge()
                    }) {
                        Text(stringResource(R.string.scene_composer_add_badge), color = ScMagenta)
                    }
                }

                if (orderedLayers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.scene_composer_no_layers),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScMuted
                    )
                } else {
                    orderedLayers.forEachIndexed { idx, layer ->
                        val isSelected = layer.id == selectedLayer?.id
                        LayerRowItem(
                            layer = layer,
                            index = idx,
                            total = orderedLayers.size,
                            selected = isSelected,
                            onSelect = { selectedLayerId = layer.id },
                            onMoveUp = { controller.moveLayerUp(layer.id) },
                            onMoveDown = { controller.moveLayerDown(layer.id) },
                            onToggleVisible = { controller.toggleLayerVisibility(layer.id) },
                            onDelete = {
                                if (selectedLayerId == layer.id) selectedLayerId = null
                                controller.removeLayer(layer.id)
                            }
                        )
                    }
                }
            }
        }

        // Selected Layer Inspector
        if (selectedLayer != null) {
            LayerInspectorCard(
                layer = selectedLayer,
                onUpdate = { transform -> controller.updateLayer(selectedLayer.id, transform) },
                onPickImage = { imagePicker.launch(arrayOf("image/*")) }
            )
        }

        // Disclosure footer
        Text(
            text = stringResource(R.string.scene_composer_disclosure),
            style = MaterialTheme.typography.labelSmall,
            color = ScMuted,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }
}

@Composable
private fun StandbySection(
    standby: StandbyScene,
    onSelectTemplate: (StandbyTemplate) -> Unit,
    onUpdateStandby: ((StandbyScene) -> StandbyScene) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ScCard),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.scene_composer_standby_title),
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val items = listOf(
                    StandbyTemplate.LIVE to R.string.scene_composer_standby_live,
                    StandbyTemplate.BRB to R.string.scene_composer_standby_brb,
                    StandbyTemplate.STARTING_SOON to R.string.scene_composer_standby_starting,
                    StandbyTemplate.PRIVACY_HOLD to R.string.scene_composer_standby_privacy,
                    StandbyTemplate.CUSTOM to R.string.scene_composer_standby_custom
                )
                items.forEach { (tmpl, resId) ->
                    FilterChip(
                        selected = standby.template == tmpl,
                        onClick = { onSelectTemplate(tmpl) },
                        label = { Text(stringResource(resId)) }
                    )
                }
            }

            if (standby.isStandbyActive) {
                HorizontalDivider(color = Color(0xFF1F2937))

                Button(
                    onClick = { onSelectTemplate(StandbyTemplate.LIVE) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScCyan,
                        contentColor = ScBg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.scene_composer_return_live),
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = standby.headline,
                    onValueChange = { text -> onUpdateStandby { it.copy(headline = text) } },
                    label = { Text(stringResource(R.string.scene_composer_standby_headline)) },
                    placeholder = { Text(StandbyScene.defaultHeadlineFor(standby.template)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = standby.subtitle,
                    onValueChange = { text -> onUpdateStandby { it.copy(subtitle = text) } },
                    label = { Text(stringResource(R.string.scene_composer_standby_subtitle)) },
                    placeholder = { Text(StandbyScene.defaultSubtitleFor(standby.template)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (standby.template == StandbyTemplate.STARTING_SOON || standby.template == StandbyTemplate.CUSTOM) {
                    Text(
                        text = stringResource(R.string.scene_composer_standby_countdown) +
                            ": " + if (standby.countdownSeconds > 0) {
                                StandbyScene.formatDurationSeconds(standby.countdownSeconds)
                            } else {
                                "Off"
                            },
                        style = MaterialTheme.typography.labelMedium,
                        color = ScCyan
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = listOf(0 to "Off", 60 to "1m", 180 to "3m", 300 to "5m", 600 to "10m")
                        presets.forEach { (sec, label) ->
                            FilterChip(
                                selected = standby.countdownSeconds == sec,
                                onClick = {
                                    onUpdateStandby {
                                        it.copy(
                                            countdownSeconds = sec,
                                            countdownStartedAtMs = if (sec > 0) System.currentTimeMillis() else 0L
                                        )
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.scene_composer_standby_show_ring),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                    Switch(
                        checked = standby.showLogoRing,
                        onCheckedChange = { checked -> onUpdateStandby { it.copy(showLogoRing = checked) } }
                    )
                }
            }
        }
    }
}

@Composable
private fun LayerRowItem(
    layer: OverlayLayer,
    index: Int,
    total: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleVisible: () -> Unit,
    onDelete: () -> Unit
) {
    val borderColor = if (selected) ScCyan else Color(0xFF243047)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0E1424))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${index + 1}. ${layer.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (layer.visible) Color.White else ScMuted,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
            val summary = when (layer.kind) {
                OverlayLayerKind.TEXT_BANNER -> layer.title.ifBlank { "(empty banner)" }
                OverlayLayerKind.CLOCK_WATERMARK ->
                    listOfNotNull(
                        layer.handleText.takeIf { it.isNotBlank() },
                        if (layer.showClock) layer.timePattern else null
                    ).joinToString(" · ").ifBlank { "(empty)" }
                OverlayLayerKind.IMAGE_BADGE ->
                    if (layer.imageUri != null) "Custom image" else "Victorious Neon Ring"
            }
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall,
                color = ScMuted,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = onMoveDown, enabled = index > 0) {
                Text(stringResource(R.string.scene_composer_layer_down), color = ScMuted)
            }
            TextButton(onClick = onMoveUp, enabled = index < total - 1) {
                Text(stringResource(R.string.scene_composer_layer_up), color = ScMuted)
            }
            TextButton(onClick = onToggleVisible) {
                Text(
                    text = stringResource(
                        if (layer.visible) R.string.scene_composer_layer_hide else R.string.scene_composer_layer_show
                    ),
                    color = ScCyan
                )
            }
            TextButton(onClick = onDelete) {
                Text(stringResource(R.string.scene_composer_layer_delete), color = ScMagenta)
            }
        }
    }
}

@Composable
private fun LayerInspectorCard(
    layer: OverlayLayer,
    onUpdate: ((OverlayLayer) -> OverlayLayer) -> Unit,
    onPickImage: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ScCard),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "${stringResource(R.string.scene_composer_inspector_title)}: ${layer.label}",
                style = MaterialTheme.typography.titleSmall,
                color = ScCyan,
                fontWeight = FontWeight.SemiBold
            )

            when (layer.kind) {
                OverlayLayerKind.TEXT_BANNER -> {
                    OutlinedTextField(
                        value = layer.title,
                        onValueChange = { v -> onUpdate { it.copy(title = v) } },
                        label = { Text(stringResource(R.string.scene_composer_field_title)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = layer.subtitle,
                        onValueChange = { v -> onUpdate { it.copy(subtitle = v) } },
                        label = { Text(stringResource(R.string.scene_composer_field_subtitle)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AccentColorPicker(
                        selectedArgb = layer.accentColorArgb,
                        onPick = { c -> onUpdate { it.copy(accentColorArgb = c) } }
                    )
                    LabeledSlider(
                        label = stringResource(R.string.scene_composer_field_pill_opacity),
                        valueText = "${(layer.pillOpacity * 100).toInt()}%",
                        value = layer.pillOpacity,
                        range = 0f..1f,
                        onChange = { v -> onUpdate { it.copy(pillOpacity = v) } }
                    )
                }

                OverlayLayerKind.CLOCK_WATERMARK -> {
                    OutlinedTextField(
                        value = layer.handleText,
                        onValueChange = { v -> onUpdate { it.copy(handleText = v) } },
                        label = { Text(stringResource(R.string.scene_composer_field_handle)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.scene_composer_field_show_clock),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                        Switch(
                            checked = layer.showClock,
                            onCheckedChange = { checked -> onUpdate { it.copy(showClock = checked) } }
                        )
                    }
                    if (layer.showClock) {
                        val patterns = listOf("HH:mm:ss", "h:mm a", "yyyy-MM-dd HH:mm")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            patterns.forEach { pat ->
                                FilterChip(
                                    selected = layer.timePattern == pat,
                                    onClick = { onUpdate { it.copy(timePattern = pat) } },
                                    label = { Text(pat) }
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.scene_composer_field_corner),
                        style = MaterialTheme.typography.labelSmall,
                        color = ScMuted
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CornerAnchor.entries.forEach { anchor ->
                            FilterChip(
                                selected = layer.corner == anchor,
                                onClick = { onUpdate { it.copy(corner = anchor) } },
                                label = { Text(anchor.name.replace('_', ' ')) }
                            )
                        }
                    }
                }

                OverlayLayerKind.IMAGE_BADGE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickImage,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.scene_composer_field_pick_image), color = ScCyan)
                        }
                        OutlinedButton(
                            onClick = { onUpdate { it.copy(imageUri = null) } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.scene_composer_field_use_ring), color = ScMagenta)
                        }
                    }
                    LabeledSlider(
                        label = stringResource(R.string.scene_composer_field_corner_radius),
                        valueText = "${layer.cornerRadiusDp.toInt()} dp",
                        value = layer.cornerRadiusDp,
                        range = 0f..OverlayLayer.MAX_CORNER_RADIUS_DP,
                        onChange = { v -> onUpdate { it.copy(cornerRadiusDp = v) } }
                    )
                }
            }

            HorizontalDivider(color = Color(0xFF1F2937))

            LabeledSlider(
                label = stringResource(R.string.scene_composer_field_x),
                valueText = "${(layer.x * 100).toInt()}%",
                value = layer.x,
                range = 0f..1f,
                onChange = { v ->
                    onUpdate {
                        it.copy(
                            x = v,
                            corner = if (it.kind == OverlayLayerKind.CLOCK_WATERMARK) CornerAnchor.CUSTOM else it.corner
                        )
                    }
                }
            )
            LabeledSlider(
                label = stringResource(R.string.scene_composer_field_y),
                valueText = "${(layer.y * 100).toInt()}%",
                value = layer.y,
                range = 0f..1f,
                onChange = { v ->
                    onUpdate {
                        it.copy(
                            y = v,
                            corner = if (it.kind == OverlayLayerKind.CLOCK_WATERMARK) CornerAnchor.CUSTOM else it.corner
                        )
                    }
                }
            )
            LabeledSlider(
                label = stringResource(R.string.scene_composer_field_scale),
                valueText = String.format(Locale.US, "%.2fx", layer.scale),
                value = layer.scale,
                range = OverlayLayer.MIN_SCALE..OverlayLayer.MAX_SCALE,
                onChange = { v -> onUpdate { it.copy(scale = v) } }
            )
            LabeledSlider(
                label = stringResource(R.string.scene_composer_field_opacity),
                valueText = "${(layer.opacity * 100).toInt()}%",
                value = layer.opacity,
                range = 0f..1f,
                onChange = { v -> onUpdate { it.copy(opacity = v) } }
            )
        }
    }
}

@Composable
private fun AccentColorPicker(
    selectedArgb: Int,
    onPick: (Int) -> Unit
) {
    val swatches = listOf(
        SceneColors.CYAN,
        SceneColors.MAGENTA,
        SceneColors.WHITE,
        SceneColors.AMBER
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.scene_composer_field_accent),
            style = MaterialTheme.typography.labelSmall,
            color = ScMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            swatches.forEach { argb ->
                val isSelected = argb == selectedArgb
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) Color.White else Color(0xFF334155),
                            shape = CircleShape
                        )
                        .clickable { onPick(argb) }
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = ScMuted)
            Text(text = valueText, style = MaterialTheme.typography.labelSmall, color = ScCyan)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = ScCyan,
                activeTrackColor = ScCyan,
                inactiveTrackColor = Color(0xFF1F2937)
            )
        )
    }
}
