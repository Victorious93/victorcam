package com.victorious.cam.streamout

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.victorious.cam.R

/**
 * Self-contained "Stream out" card for the main screen: push the live feed over RTMP / SRT / RTSP
 * and optionally serve a local MJPEG preview. Reads the feed through LiveFeed, so it needs no
 * reference to the main screen's pipeline. The stream URL is kept in memory only (stream keys are secrets).
 */
@Composable
fun StreamOutPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by StreamOutController.state.collectAsState()
    val preview by StreamOutController.preview.collectAsState()

    var url by remember { mutableStateOf("") }
    var showUrl by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableStateOf(StreamQuality.HD_720) }
    var mic by rememberSaveable { mutableStateOf(false) }
    var autoReconnect by rememberSaveable { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }

    fun startNow(withMic: Boolean) {
        when (val parsed = StreamTargetParser.parse(url)) {
            is TargetParse.Error -> message = parsed.message
            is TargetParse.Ok -> {
                val settings = StreamOutSettings.from(
                    quality,
                    audio = if (withMic) StreamAudio.MICROPHONE else StreamAudio.NONE,
                    autoReconnect = autoReconnect
                )
                message = StreamOutController.start(context, parsed.target, settings)
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startNow(true) else {
            mic = false
            message = context.getString(R.string.stream_out_mic_denied)
        }
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.stream_out_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.stream_out_disclosure), style = MaterialTheme.typography.bodySmall)

            OutlinedTextField(
                value = url,
                onValueChange = { url = it; message = null },
                label = { Text(stringResource(R.string.stream_out_url_label)) },
                placeholder = { Text("srt://192.168.1.20:9000") },
                singleLine = true,
                enabled = !state.isActive,
                visualTransformation = if (showUrl) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    TextButton(onClick = { showUrl = !showUrl }) {
                        Text(if (showUrl) stringResource(R.string.stream_out_hide) else stringResource(R.string.stream_out_show))
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StreamQuality.entries.forEach { q ->
                    FilterChip(
                        selected = quality == q,
                        onClick = { if (!state.isActive) quality = q },
                        label = { Text(q.label) }
                    )
                }
            }
            ToggleRow(stringResource(R.string.stream_out_mic), mic, enabled = !state.isActive) { mic = it }
            ToggleRow(stringResource(R.string.stream_out_reconnect), autoReconnect, enabled = !state.isActive) { autoReconnect = it }

            if (state.isActive) {
                Button(onClick = { StreamOutController.stop() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.stream_out_stop))
                }
            } else {
                Button(
                    onClick = {
                        val needsMic = mic && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                        if (needsMic) micPermission.launch(Manifest.permission.RECORD_AUDIO) else startNow(mic)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.stream_out_start)) }
            }
            Text(statusLine(state), style = MaterialTheme.typography.bodyMedium)
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            HorizontalDivider()
            ToggleRow(stringResource(R.string.stream_out_preview), preview.running) { on ->
                if (on) StreamOutController.startPreview(context) else StreamOutController.stopPreview()
            }
            Text(
                "Preview is unencrypted. Use a trusted private network and keep the link private.",
                style = MaterialTheme.typography.bodySmall
            )
            preview.urls?.let { urls ->
                SelectionContainer { Text(urls.page, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(urls.page)) }) { Text(stringResource(R.string.stream_out_copy_page)) }
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(urls.mjpeg)) }) { Text(stringResource(R.string.stream_out_copy_mjpeg)) }
                }
            }
            preview.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Text(stringResource(R.string.stream_out_pc_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

private fun statusLine(state: StreamOutState): String = when (state) {
    StreamOutState.Idle -> "Not streaming"
    is StreamOutState.Connecting -> "Connecting to " + state.displayUrl + if (state.attempt > 0) " (retry " + state.attempt + ")" else ""
    is StreamOutState.Live -> "LIVE to " + state.displayUrl + if (state.bitrateKbps > 0) " · " + state.bitrateKbps + " kbps" else ""
    is StreamOutState.Reconnecting -> state.reason + ". Retry " + state.attempt + " in " + (state.delayMs / 1000) + " s"
    is StreamOutState.Failed -> "Stopped: " + state.reason
}
