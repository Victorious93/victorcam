package com.victorious.cam.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.cam.R
import com.victorious.cam.audio.mixer.AudioMixerController
import com.victorious.cam.audio.mixer.AudioMixerEngine
import com.victorious.cam.audio.mixer.AudioSampleRate
import com.victorious.cam.audio.mixer.ChannelState
import com.victorious.cam.audio.mixer.MeterLevel
import com.victorious.cam.audio.mixer.MixerChannelId
import com.victorious.cam.audio.mixer.TestToneMode
import java.util.Locale

private val NeonBg = Color(0xFF0B0F1A)
private val NeonCard = Color(0xFF12182B)
private val NeonCyan = Color(0xFF00E5FF)
private val NeonMagenta = Color(0xFFFF2BD6)
private val NeonClip = Color(0xFFFF4D6D)
private val NeonMutedText = Color(0xFF94A3B8)

@Composable
fun AudioMixerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val controller = remember { AudioMixerController.get(context) }
    val state by controller.state.collectAsState()
    val meters by controller.meters.collectAsState()
    val isRunning by controller.isRunning.collectAsState()

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        controller.refreshMicPermission()
    }

    DisposableEffect(Unit) {
        controller.refreshMicPermission()
        onDispose { }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NeonBg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text(stringResource(R.string.audio_mixer_back), color = NeonCyan)
            }
            Text(
                text = stringResource(R.string.audio_mixer_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Button(
                onClick = { if (isRunning) controller.stopEngine() else controller.startEngine() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning) NeonMagenta else NeonCyan,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    if (isRunning) stringResource(R.string.audio_mixer_engine_stop)
                    else stringResource(R.string.audio_mixer_engine_start),
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Text(
            text = stringResource(R.string.audio_mixer_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = NeonMutedText
        )

        // Sample rate & channel mode bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.sampleRate == AudioSampleRate.HZ_44100,
                onClick = { controller.update(state.copy(sampleRate = AudioSampleRate.HZ_44100)) },
                label = { Text("44.1 kHz") }
            )
            FilterChip(
                selected = state.sampleRate == AudioSampleRate.HZ_48000,
                onClick = { controller.update(state.copy(sampleRate = AudioSampleRate.HZ_48000)) },
                label = { Text("48 kHz") }
            )
            FilterChip(
                selected = state.stereo,
                onClick = { controller.update(state.copy(stereo = !state.stereo)) },
                label = { Text(if (state.stereo) "Stereo" else "Mono") }
            )
        }

        // Microphone permission banner
        if (!state.micPermissionGranted) {
            Card(
                colors = CardDefaults.cardColors(containerColor = NeonCard),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NeonMagenta.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.audio_mixer_mic_perm_missing),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                    OutlinedButton(onClick = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                        Text(stringResource(R.string.audio_mixer_mic_perm_grant), color = NeonCyan)
                    }
                }
            }
        }

        // Channel 1: Microphone
        ChannelStripCard(
            title = stringResource(R.string.audio_mixer_ch_mic),
            accent = NeonCyan,
            channel = state.microphone,
            meter = meters.microphone,
            audible = state.isChannelAudible(MixerChannelId.MICROPHONE),
            onGainChange = { g -> controller.updateChannel(MixerChannelId.MICROPHONE) { it.copy(gain = g) } },
            onToggleMute = { controller.updateChannel(MixerChannelId.MICROPHONE) { it.copy(muted = !it.muted) } },
            onToggleSolo = { controller.updateChannel(MixerChannelId.MICROPHONE) { it.copy(solo = !it.solo) } },
            extraContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.audio_mixer_noise_gate) +
                            " (" + state.microphone.noiseGateThresholdDb.toInt() + " dB)",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                    Switch(
                        checked = state.microphone.noiseGateEnabled,
                        onCheckedChange = { enabled ->
                            controller.updateChannel(MixerChannelId.MICROPHONE) { it.copy(noiseGateEnabled = enabled) }
                        }
                    )
                }
                if (state.microphone.noiseGateEnabled) {
                    Slider(
                        value = state.microphone.noiseGateThresholdDb,
                        onValueChange = { db ->
                            controller.updateChannel(MixerChannelId.MICROPHONE) { it.copy(noiseGateThresholdDb = db) }
                        },
                        valueRange = ChannelState.MIN_NOISE_GATE_DB..ChannelState.MAX_NOISE_GATE_DB,
                        colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan)
                    )
                }
            }
        )

        // Channel 2: Clip / Media Audio
        ChannelStripCard(
            title = stringResource(R.string.audio_mixer_ch_clip),
            accent = NeonMagenta,
            channel = state.clipAudio,
            meter = meters.clipAudio,
            audible = state.isChannelAudible(MixerChannelId.CLIP_AUDIO),
            onGainChange = { g -> controller.updateChannel(MixerChannelId.CLIP_AUDIO) { it.copy(gain = g) } },
            onToggleMute = { controller.updateChannel(MixerChannelId.CLIP_AUDIO) { it.copy(muted = !it.muted) } },
            onToggleSolo = { controller.updateChannel(MixerChannelId.CLIP_AUDIO) { it.copy(solo = !it.solo) } }
        )

        // Channel 3: Test Tone / Ambience
        ChannelStripCard(
            title = stringResource(R.string.audio_mixer_ch_tone),
            accent = NeonCyan,
            channel = state.testTone,
            meter = meters.testTone,
            audible = state.isChannelAudible(MixerChannelId.TEST_TONE),
            onGainChange = { g -> controller.updateChannel(MixerChannelId.TEST_TONE) { it.copy(gain = g) } },
            onToggleMute = { controller.updateChannel(MixerChannelId.TEST_TONE) { it.copy(muted = !it.muted) } },
            onToggleSolo = { controller.updateChannel(MixerChannelId.TEST_TONE) { it.copy(solo = !it.solo) } },
            extraContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToneModeChip(
                        label = stringResource(R.string.audio_mixer_tone_silence),
                        selected = state.testToneMode == TestToneMode.SILENCE,
                        onClick = { controller.update(state.copy(testToneMode = TestToneMode.SILENCE)) }
                    )
                    ToneModeChip(
                        label = stringResource(R.string.audio_mixer_tone_440),
                        selected = state.testToneMode == TestToneMode.TONE_440HZ,
                        onClick = { controller.update(state.copy(testToneMode = TestToneMode.TONE_440HZ)) }
                    )
                    ToneModeChip(
                        label = stringResource(R.string.audio_mixer_tone_1k),
                        selected = state.testToneMode == TestToneMode.TONE_1KHZ,
                        onClick = { controller.update(state.copy(testToneMode = TestToneMode.TONE_1KHZ)) }
                    )
                }
            }
        )

        // Master Bus
        Card(
            colors = CardDefaults.cardColors(containerColor = NeonCard),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.5.dp,
                    brush = Brush.horizontalGradient(listOf(NeonCyan, NeonMagenta)),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.audio_mixer_ch_master),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatGainLabel(state.masterGain),
                            style = MaterialTheme.typography.bodySmall,
                            color = NeonCyan
                        )
                        FilterChip(
                            selected = state.masterMuted,
                            onClick = { controller.update(state.copy(masterMuted = !state.masterMuted)) },
                            label = { Text(stringResource(R.string.audio_mixer_mute)) }
                        )
                    }
                }
                NeonLevelMeter(meter = meters.master, accent = NeonMagenta)
                Slider(
                    value = state.masterGain,
                    onValueChange = { controller.update(state.copy(masterGain = it)) },
                    valueRange = ChannelState.MIN_GAIN..ChannelState.MAX_GAIN,
                    colors = SliderDefaults.colors(thumbColor = NeonMagenta, activeTrackColor = NeonCyan)
                )
            }
        }

        // Output Routing
        Card(
            colors = CardDefaults.cardColors(containerColor = NeonCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.audio_mixer_routing_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                RoutingSwitchRow(
                    label = stringResource(R.string.audio_mixer_route_capture),
                    checked = state.routing.toLiveCapture,
                    onCheckedChange = { on -> controller.updateRouting { it.copy(toLiveCapture = on) } }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                RoutingSwitchRow(
                    label = stringResource(R.string.audio_mixer_route_stream),
                    checked = state.routing.toStreamOut,
                    onCheckedChange = { on -> controller.updateRouting { it.copy(toStreamOut = on) } }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                RoutingSwitchRow(
                    label = stringResource(R.string.audio_mixer_route_monitor),
                    checked = state.routing.toLocalMonitor,
                    onCheckedChange = { on -> controller.updateRouting { it.copy(toLocalMonitor = on) } }
                )
            }
        }

        OutlinedButton(
            onClick = { controller.resetDefaults() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.audio_mixer_reset), color = NeonCyan)
        }
    }
}

@Composable
private fun ChannelStripCard(
    title: String,
    accent: Color,
    channel: ChannelState,
    meter: MeterLevel,
    audible: Boolean,
    onGainChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    extraContent: (@Composable () -> Unit)? = null
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NeonCard),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (audible) accent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.1f),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (audible) Color.White else NeonMutedText
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatGainLabel(channel.gain),
                        style = MaterialTheme.typography.bodySmall,
                        color = accent
                    )
                    FilterChip(
                        selected = channel.muted,
                        onClick = onToggleMute,
                        label = { Text(stringResource(R.string.audio_mixer_mute)) }
                    )
                    FilterChip(
                        selected = channel.solo,
                        onClick = onToggleSolo,
                        label = { Text(stringResource(R.string.audio_mixer_solo)) }
                    )
                }
            }
            NeonLevelMeter(meter = meter, accent = accent)
            Slider(
                value = channel.gain,
                onValueChange = onGainChange,
                valueRange = ChannelState.MIN_GAIN..ChannelState.MAX_GAIN,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
            )
            if (extraContent != null) {
                extraContent()
            }
        }
    }
}

@Composable
private fun NeonLevelMeter(meter: MeterLevel, accent: Color) {
    val rmsFrac = dbfsToFraction(meter.rmsDbfs)
    val peakFrac = dbfsToFraction(meter.peakDbfs)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            if (peakFrac > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(peakFrac)
                        .background(if (meter.clipping) NeonClip else accent.copy(alpha = 0.35f))
                )
            }
            if (rmsFrac > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(rmsFrac)
                        .background(
                            Brush.horizontalGradient(
                                listOf(NeonCyan, if (meter.clipping) NeonClip else NeonMagenta)
                            )
                        )
                )
            }
        }
        Text(
            text = if (meter.peakDbfs <= MeterLevel.MIN_DBFS + 0.5f) "-∞ dB"
            else String.format(Locale.US, "%+.0f dB", meter.peakDbfs),
            style = MaterialTheme.typography.labelSmall,
            color = if (meter.clipping) NeonClip else NeonMutedText,
            modifier = Modifier.width(50.dp)
        )
        if (meter.clipping) {
            Text(
                text = stringResource(R.string.audio_mixer_clip_warn),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = NeonClip
            )
        }
    }
}

@Composable
private fun ToneModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun RoutingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun dbfsToFraction(dbfs: Float): Float {
    val floor = -60f
    return ((dbfs - floor) / (0f - floor)).coerceIn(0f, 1f)
}

private fun formatGainLabel(gain: Float): String {
    val pct = (gain * 100f).toInt()
    val db = AudioMixerEngine.gainToDb(gain)
    return if (gain <= 0f) "0% (-∞ dB)" else String.format(Locale.US, "%d%% (%+.1f dB)", pct, db)
}
