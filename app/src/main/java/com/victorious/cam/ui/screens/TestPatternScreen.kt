package com.victorious.cam.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.cam.R
import com.victorious.cam.effects.EffectsController
import com.victorious.cam.pipeline.FramePipeline
import com.victorious.cam.testpattern.TestPatternConfig
import com.victorious.cam.testpattern.TestPatternController
import com.victorious.cam.testpattern.TestPatternFeedSource
import com.victorious.cam.testpattern.TestPatternFps
import com.victorious.cam.testpattern.TestPatternKind
import com.victorious.cam.testpattern.TestPatternResolution
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val NeonCyan = Color(0xFF00E5FF)
private val NeonMagenta = Color(0xFFFF2BD6)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestPatternScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { TestPatternController.get(context) }
    val config by controller.config.collectAsState()

    val pipeline = remember { FramePipeline().also { EffectsController.get(context).attach(it) } }
    val source = remember { TestPatternFeedSource(context).also { it.bindPipeline(pipeline) } }
    var running by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(source.statusLine()) }

    DisposableEffect(Unit) {
        pipeline.start()
        onDispose {
            scope.launch { source.stop() }
            pipeline.stop()
        }
    }

    // Keep the status line fresh while running (settings can change live).
    LaunchedEffect(running) {
        while (running) {
            status = source.statusLine()
            delay(500L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(onClick = onBack) { Text(stringResource(R.string.test_pattern_back)) }
            Text(
                text = stringResource(R.string.test_pattern_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
        }

        Text(
            text = stringResource(R.string.test_pattern_disclosure),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        FeedPreview(pipeline = pipeline, label = stringResource(R.string.test_pattern_title))
        Text(status, style = MaterialTheme.typography.bodySmall)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        source.start()
                            .onSuccess { running = true; paused = false; status = source.statusLine() }
                            .onFailure { status = it.message ?: source.statusLine() }
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.test_pattern_activate)) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        source.stop()
                        running = false
                        paused = false
                        status = source.statusLine()
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(stringResource(R.string.test_pattern_stop)) }
        }
        if (running) {
            OutlinedButton(
                onClick = {
                    if (paused) source.resume() else source.pause()
                    paused = !paused
                    status = source.statusLine()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (paused) R.string.test_pattern_resume else R.string.test_pattern_pause))
            }
        }

        SectionCard(title = stringResource(R.string.test_pattern_pattern_heading)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TestPatternKind.entries.forEach { kind ->
                    FilterChip(
                        selected = config.kind == kind,
                        onClick = { controller.update(config.copy(kind = kind)) },
                        label = { Text(kind.label) }
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.test_pattern_output_heading)) {
            Text(stringResource(R.string.test_pattern_resolution), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TestPatternResolution.entries.forEach { res ->
                    FilterChip(
                        selected = config.resolution == res,
                        onClick = { controller.update(config.copy(resolution = res)) },
                        label = { Text(res.label) }
                    )
                }
            }
            Text(stringResource(R.string.test_pattern_fps), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TestPatternFps.entries.forEach { f ->
                    FilterChip(
                        selected = config.fps == f,
                        onClick = { controller.update(config.copy(fps = f)) },
                        label = { Text(f.fps.toString() + " fps") }
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.test_pattern_hud_heading)) {
            ToggleRow(stringResource(R.string.test_pattern_hud_frame), config.hud.frameCounter) {
                controller.update(config.copy(hud = config.hud.copy(frameCounter = it)))
            }
            ToggleRow(stringResource(R.string.test_pattern_hud_timestamp), config.hud.timestamp) {
                controller.update(config.copy(hud = config.hud.copy(timestamp = it)))
            }
            ToggleRow(stringResource(R.string.test_pattern_hud_fps), config.hud.measuredFps) {
                controller.update(config.copy(hud = config.hud.copy(measuredFps = it)))
            }
            ToggleRow(stringResource(R.string.test_pattern_hud_resolution), config.hud.resolutionInfo) {
                controller.update(config.copy(hud = config.hud.copy(resolutionInfo = it)))
            }
            OutlinedTextField(
                value = config.customLabel,
                onValueChange = { controller.update(config.copy(customLabel = it.take(TestPatternConfig.MAX_LABEL_LENGTH))) },
                label = { Text(stringResource(R.string.test_pattern_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        SectionCard(title = stringResource(R.string.test_pattern_sync_heading)) {
            Text(stringResource(R.string.test_pattern_sync_interval), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2).forEach { secs ->
                    FilterChip(
                        selected = config.syncIntervalSeconds == secs,
                        onClick = { controller.update(config.copy(syncIntervalSeconds = secs)) },
                        label = { Text(secs.toString() + " s") }
                    )
                }
            }
            ToggleRow(stringResource(R.string.test_pattern_beep), config.syncBeepEnabled) {
                controller.update(config.copy(syncBeepEnabled = it))
            }
            Text(
                text = stringResource(R.string.test_pattern_sync_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = NeonMagenta, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
