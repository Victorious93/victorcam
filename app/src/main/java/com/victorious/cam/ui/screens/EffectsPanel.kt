package com.victorious.cam.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.cam.effects.BackgroundMode
import com.victorious.cam.effects.ColorPreset
import com.victorious.cam.effects.EffectsConfig
import com.victorious.cam.effects.EffectsController
import com.victorious.cam.effects.TransformMath
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Background colours offered for [BackgroundMode.COLOR]: fleet colours, black, white, green screen. */
private val BACKGROUND_SWATCHES = listOf(
    EffectsConfig.FLEET_BACKGROUND to "Fleet dark",
    0xFF000000.toInt() to "Black",
    0xFF00E5FF.toInt() to "Cyan",
    0xFFFF2BD6.toInt() to "Magenta",
    0xFF00B140.toInt() to "Green screen",
    0xFFFFFFFF.toInt() to "White",
)

/**
 * Effects controls for the live feed: on/off, background blur/colour/image, colour filters
 * and .cube LUTs, and zoom/pan/rotate/mirror. Settings apply to everything the pipeline
 * outputs and are saved across launches.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EffectsPanel(pipeline: FramePipeline, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val controller = remember { EffectsController.get(context) }
    val cfg by controller.config.collectAsState()
    val status by controller.status.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }

    fun edit(block: (EffectsConfig) -> EffectsConfig) {
        controller.update(block(controller.config.value))
    }

    // Still sources push one frame, so re-run the effects on it when settings change.
    LaunchedEffect(cfg) {
        delay(60L)
        withContext(Dispatchers.Default) { pipeline.reprocess() }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            keepReadAccess(context, uri)
            edit { it.copy(background = BackgroundMode.IMAGE, backgroundImageUri = uri.toString()) }
        }
    }
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            keepReadAccess(context, uri)
            edit { it.copy(lutUri = uri.toString()) }
        }
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Effects",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide" else "Adjust") }
                Switch(
                    checked = cfg.enabled,
                    onCheckedChange = { on -> edit { it.copy(enabled = on) } },
                    modifier = Modifier.semantics { contentDescription = "Effects on or off" }
                )
            }
            Text(
                "Streaming effects for your own feed: framing, colour and background. " +
                    "No face swap, and not for getting past liveness or identity checks.",
                style = MaterialTheme.typography.bodySmall
            )
            if (!expanded) return@Column
            if (!cfg.enabled) {
                Text("Effects are off. Turn the switch on to apply these settings.", style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("Background")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BackgroundMode.entries.forEach { mode ->
                    FilterChip(
                        selected = cfg.background == mode,
                        onClick = { edit { it.copy(background = mode) } },
                        label = { Text(mode.label()) }
                    )
                }
            }
            when (cfg.background) {
                BackgroundMode.BLUR -> LabeledSlider(
                    "Blur strength", cfg.blurRadius.toFloat(),
                    EffectsConfig.MIN_BLUR.toFloat()..EffectsConfig.MAX_BLUR.toFloat(),
                    steps = EffectsConfig.MAX_BLUR - EffectsConfig.MIN_BLUR - 1,
                    format = { it.roundToInt().toString() }
                ) { v -> edit { it.copy(blurRadius = v.roundToInt()) } }
                BackgroundMode.COLOR -> ColorSwatches(cfg.backgroundColor) { c -> edit { it.copy(backgroundColor = c) } }
                BackgroundMode.IMAGE -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Pick image") }
                        Text(
                            cfg.backgroundImageUri?.let { shortName(it) } ?: "No image picked",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                BackgroundMode.NONE -> Unit
            }
            if (cfg.background != BackgroundMode.NONE) {
                LabeledSlider("Edge softness", cfg.edgeSoftness, 0f..0.5f, format = ::percent) { v ->
                    edit { it.copy(edgeSoftness = v) }
                }
                LabeledSlider("Person cut-off", cfg.maskThreshold, 0.05f..0.95f, format = ::percent) { v ->
                    edit { it.copy(maskThreshold = v) }
                }
                Text(
                    "Runs on the phone with a bundled model; frames are never uploaded.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            status.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            SectionTitle("Colour")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ColorPreset.entries.forEach { p ->
                    FilterChip(
                        selected = cfg.preset == p,
                        onClick = { edit { it.copy(preset = p) } },
                        label = { Text(p.label) }
                    )
                }
            }
            if (cfg.preset != ColorPreset.NONE) {
                LabeledSlider("Filter strength", cfg.presetIntensity, 0f..1f, format = ::percent) { v ->
                    edit { it.copy(presetIntensity = v) }
                }
            }
            LabeledSlider("Brightness", cfg.brightness, -1f..1f, format = ::signedPercent) { v -> edit { it.copy(brightness = v) } }
            LabeledSlider("Contrast", cfg.contrast, 0f..2f, format = ::percent) { v -> edit { it.copy(contrast = v) } }
            LabeledSlider("Saturation", cfg.saturation, 0f..2f, format = ::percent) { v -> edit { it.copy(saturation = v) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { lutPicker.launch(arrayOf("*/*")) }) { Text("Load .cube LUT") }
                if (cfg.lutUri != null) {
                    TextButton(onClick = { edit { it.copy(lutUri = null) } }) { Text("Remove") }
                }
            }
            cfg.lutUri?.let { uri ->
                Text(shortName(uri), style = MaterialTheme.typography.bodySmall)
                LabeledSlider("LUT strength", cfg.lutIntensity, 0f..1f, format = ::percent) { v ->
                    edit { it.copy(lutIntensity = v) }
                }
            }

            SectionTitle("Framing")
            LabeledSlider("Zoom", cfg.zoom, 1f..EffectsConfig.MAX_ZOOM, format = { "%.1f×".format(it) }) { v ->
                edit { it.copy(zoom = v) }
            }
            val canPan = TransformMath.effectiveScale(pipeline.width, pipeline.height, cfg) > 1.001f
            LabeledSlider("Pan left/right", cfg.panX, -1f..1f, enabled = canPan, format = ::signedPercent) { v ->
                edit { it.copy(panX = v) }
            }
            LabeledSlider("Pan up/down", cfg.panY, -1f..1f, enabled = canPan, format = ::signedPercent) { v ->
                edit { it.copy(panY = v) }
            }
            LabeledSlider("Rotate", cfg.rotationDegrees, -180f..180f, format = { "${it.roundToInt()}°" }) { v ->
                edit { it.copy(rotationDegrees = v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    edit { it.copy(rotationDegrees = EffectsConfig.wrapDegrees(it.rotationDegrees + 90f)) }
                }) { Text("Rotate 90°") }
                OutlinedButton(onClick = { edit { it.copy(zoom = 1f, panX = 0f, panY = 0f, rotationDegrees = 0f) } }) {
                    Text("Reset framing")
                }
            }
            SwitchRow("Fill corners when rotated", cfg.fillOnRotate) { on -> edit { it.copy(fillOnRotate = on) } }
            SwitchRow("Mirror left/right", cfg.mirrorHorizontal) { on -> edit { it.copy(mirrorHorizontal = on) } }
            SwitchRow("Flip upside down", cfg.mirrorVertical) { on -> edit { it.copy(mirrorVertical = on) } }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { edit { it.reset() } }) { Text("Reset all effects") }
                if (cfg.enabled && !cfg.isIdentity && status.lastFrameMillis > 0) {
                    Text("${status.lastFrameMillis} ms per frame", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun BackgroundMode.label(): String = when (this) {
    BackgroundMode.NONE -> "None"
    BackgroundMode.BLUR -> "Blur"
    BackgroundMode.COLOR -> "Colour"
    BackgroundMode.IMAGE -> "Image"
}

private fun percent(v: Float): String = "${(v * 100).roundToInt()}%"

private fun signedPercent(v: Float): String {
    val p = (v * 100).roundToInt()
    return if (p > 0) "+$p%" else "$p%"
}

private fun shortName(uri: String): String =
    Uri.decode(uri).substringAfterLast('/').substringAfterLast(':').ifBlank { uri }.take(48)

private fun keepReadAccess(context: Context, uri: Uri) {
    try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (_: SecurityException) {
        // Not every provider offers persistable grants; the pick still works this session.
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    enabled: Boolean = true,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(format(value), style = MaterialTheme.typography.bodySmall)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps, enabled = enabled)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ColorSwatches(selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BACKGROUND_SWATCHES.forEach { (argb, name) ->
            val isSelected = argb == selected
            Box(
                Modifier
                    .size(34.dp)
                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) Color(0xFF00E5FF) else Color.Gray, CircleShape)
                    .padding(4.dp)
                    .background(Color(argb), CircleShape)
                    .clickable { onPick(argb) }
                    .semantics { contentDescription = name }
            )
        }
    }
}
