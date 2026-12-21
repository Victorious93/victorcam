package com.victorious.cam.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.cam.R
import com.victorious.cam.camera.CameraLens
import com.victorious.cam.camera.CameraPermission
import com.victorious.cam.camera.CameraResolution
import com.victorious.cam.pipeline.FramePipeline
import com.victorious.cam.remotecam.PairingDecodeResult
import com.victorious.cam.remotecam.RemoteCamCommand
import com.victorious.cam.remotecam.RemoteCamConnectionState
import com.victorious.cam.remotecam.RemoteCamHostController
import com.victorious.cam.remotecam.RemoteCamHostState
import com.victorious.cam.remotecam.RemoteCamMode
import com.victorious.cam.remotecam.RemoteCamNetworkAddress
import com.victorious.cam.remotecam.RemoteCamPairing
import com.victorious.cam.remotecam.RemoteCamPairingPayload
import com.victorious.cam.remotecam.RemoteCamQr
import com.victorious.cam.remotecam.RemoteCameraFeedSource
import kotlinx.coroutines.launch

private val NeonBg = Color(0xFF0B0F1A)
private val NeonCyan = Color(0xFF00E5FF)
private val NeonMagenta = Color(0xFFFF2BD6)

@Composable
fun RemoteCameraScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hostState by RemoteCamHostController.state.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var hasCameraPerm by remember { mutableStateOf(CameraPermission.isGranted(context)) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPerm = granted }

    val receiverPipeline = remember { FramePipeline(1280, 720) }
    val receiverSource = remember {
        RemoteCameraFeedSource(context).also { it.bindPipeline(receiverPipeline) }
    }
    DisposableEffect(Unit) {
        onDispose {
            scope.launch {
                receiverSource.stop()
                receiverPipeline.stop()
            }
        }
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
            Text(
                text = stringResource(R.string.remote_cam_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = NeonCyan
            )
            OutlinedButton(onClick = onBack) {
                Text(stringResource(R.string.remote_cam_back))
            }
        }

        // Persistent disclosure reminder
        Text(
            text = stringResource(R.string.remote_cam_disclosure),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Always-visible active hosting badge + instant Stop button whenever Phone A is sharing
        if (hostState.isHosting) {
            ActiveHostingBanner(
                hostState = hostState,
                onStop = { RemoteCamHostController.stop(context) }
            )
        }

        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.remote_cam_tab_host)) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.remote_cam_tab_receive)) }
            )
        }

        if (selectedTab == 0) {
            HostTab(
                context = context,
                hostState = hostState,
                hasCameraPerm = hasCameraPerm,
                onRequestCameraPerm = { permLauncher.launch(Manifest.permission.CAMERA) }
            )
        } else {
            ReceiveTab(
                context = context,
                receiverSource = receiverSource,
                receiverPipeline = receiverPipeline
            )
        }
    }
}

@Composable
private fun ActiveHostingBanner(
    hostState: RemoteCamHostState,
    onStop: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, NeonMagenta, RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1F1028))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.remote_cam_active_badge),
                    color = NeonMagenta,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
                val peerLine = if (hostState.mode == RemoteCamMode.DIRECT) {
                    "${hostState.mode.label} · ${hostState.clientCount} peer(s) connected"
                } else {
                    "${hostState.mode.label} · ${hostState.relayDisplayUrl.orEmpty()}"
                }
                Text(
                    text = peerLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White
                )
            }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = NeonMagenta, contentColor = Color.Black)
            ) {
                Text(stringResource(R.string.remote_cam_stop), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HostTab(
    context: Context,
    hostState: RemoteCamHostState,
    hasCameraPerm: Boolean,
    onRequestCameraPerm: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(hostState.mode) }
    var candidates by remember { mutableStateOf(RemoteCamNetworkAddress.currentCandidates()) }
    var selectedHostIp by remember(candidates) {
        mutableStateOf(candidates.firstOrNull()?.address.orEmpty())
    }
    var portText by remember { mutableStateOf(RemoteCamPairingPayload.DEFAULT_PORT.toString()) }
    var relayPushUrl by remember { mutableStateOf("") }
    var relayPullUrl by remember { mutableStateOf("") }
    var copyFeedback by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Mode toggle
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == RemoteCamMode.DIRECT,
                onClick = { if (!hostState.isHosting) mode = RemoteCamMode.DIRECT },
                label = { Text(stringResource(R.string.remote_cam_mode_direct)) }
            )
            FilterChip(
                selected = mode == RemoteCamMode.RELAY,
                onClick = { if (!hostState.isHosting) mode = RemoteCamMode.RELAY },
                label = { Text(stringResource(R.string.remote_cam_mode_relay)) }
            )
        }

        if (!hostState.isHosting) {
            if (mode == RemoteCamMode.DIRECT) {
                Text(
                    text = stringResource(R.string.remote_cam_select_ip),
                    style = MaterialTheme.typography.labelLarge,
                    color = NeonCyan
                )
                if (candidates.isEmpty()) {
                    Text(
                        text = stringResource(R.string.remote_cam_no_ip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        candidates.forEach { ep ->
                            FilterChip(
                                selected = selectedHostIp == ep.address,
                                onClick = { selectedHostIp = ep.address },
                                label = { Text(ep.displayLabel) }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = selectedHostIp,
                        onValueChange = { selectedHostIp = it },
                        label = { Text(stringResource(R.string.remote_cam_manual_host)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.remote_cam_port_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(0.5f)
                    )
                }
                TextButton(onClick = {
                    candidates = RemoteCamNetworkAddress.currentCandidates()
                    if (selectedHostIp.isBlank()) {
                        selectedHostIp = candidates.firstOrNull()?.address.orEmpty()
                    }
                }) {
                    Text(stringResource(R.string.remote_cam_refresh_ip))
                }
            } else {
                OutlinedTextField(
                    value = relayPushUrl,
                    onValueChange = {
                        relayPushUrl = it
                        relayPullUrl = RemoteCamPairing.deriveRelayPullUrl(it)
                    },
                    label = { Text(stringResource(R.string.remote_cam_relay_push_label)) },
                    placeholder = { Text(stringResource(R.string.remote_cam_relay_push_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = relayPullUrl,
                    onValueChange = { relayPullUrl = it },
                    label = { Text(stringResource(R.string.remote_cam_relay_pull_label)) },
                    placeholder = { Text(stringResource(R.string.remote_cam_relay_pull_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (!hasCameraPerm) {
            Button(
                onClick = onRequestCameraPerm,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.remote_cam_grant_camera))
            }
        } else if (!hostState.isHosting) {
            Button(
                onClick = {
                    scope.launch {
                        if (mode == RemoteCamMode.DIRECT) {
                            val p = portText.toIntOrNull()?.takeIf { it in 1..65535 }
                                ?: RemoteCamPairingPayload.DEFAULT_PORT
                            RemoteCamHostController.startDirect(context, selectedHostIp, p)
                        } else {
                            RemoteCamHostController.startRelay(context, relayPushUrl, relayPullUrl)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black)
            ) {
                Text(stringResource(R.string.remote_cam_start_hosting), fontWeight = FontWeight.Bold)
            }
        } else {
            OutlinedButton(
                onClick = { RemoteCamHostController.stop(context) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.remote_cam_stop_hosting))
            }
        }

        hostState.error?.let { err ->
            Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        if (hostState.isHosting) {
            // Local camera preview
            FeedPreview(
                pipeline = RemoteCamHostController.hostPipeline,
                label = "Host camera preview"
            )

            // Local quick controls on Phone A
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val cs = hostState.cameraSettings
                OutlinedButton(
                    onClick = {
                        val nextLens = if (cs.lens == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK
                        RemoteCamHostController.updateLocalSettings(
                            cs.copy(lens = nextLens, torch = if (nextLens == CameraLens.FRONT) false else cs.torch)
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("${stringResource(R.string.remote_cam_flip_lens)} (${cs.lens.label})")
                }
                OutlinedButton(
                    onClick = {
                        RemoteCamHostController.updateLocalSettings(cs.copy(torch = !cs.torch))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("${stringResource(R.string.remote_cam_torch)}: ${if (cs.torch) "ON" else "OFF"}")
                }
            }

            // QR code + manual copy pairing card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NeonCyan.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.remote_cam_qr_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = NeonCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                    hostState.qrMatrix?.let { qr ->
                        QrCodeCanvas(
                            matrix = qr,
                            modifier = Modifier
                                .size(220.dp)
                                .background(Color.White, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        )
                    }
                    hostState.pairingPayload?.let { payload ->
                        Text(
                            text = payload.redactedSummary(),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Button(
                        onClick = {
                            hostState.pairingUri?.let { uri ->
                                copyToClipboard(context, uri)
                                copyFeedback = context.getString(R.string.remote_cam_copied)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.remote_cam_copy_code))
                    }
                    copyFeedback?.let {
                        Text(text = it, style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                    }
                    Text(
                        text = stringResource(R.string.remote_cam_session_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiveTab(
    context: Context,
    receiverSource: RemoteCameraFeedSource,
    receiverPipeline: FramePipeline
) {
    val scope = rememberCoroutineScope()
    val connState by receiverSource.connectionState.collectAsState()
    val statusDetail by receiverSource.statusDetail.collectAsState()
    val remoteStatus by receiverSource.remoteStatus.collectAsState()

    var pairingInput by remember { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }
    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(RemoteCamPairingPayload.DEFAULT_PORT.toString()) }
    var manualToken by remember { mutableStateOf("") }
    var manualRelay by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var controlFeedback by remember { mutableStateOf<String?>(null) }

    val isConnectedOrTrying = connState == RemoteCamConnectionState.CONNECTED ||
        connState == RemoteCamConnectionState.CONNECTING ||
        connState == RemoteCamConnectionState.RECONNECTING

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = pairingInput,
                onValueChange = { pairingInput = it },
                label = { Text(stringResource(R.string.remote_cam_paste_label)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = {
                readClipboard(context)?.let { pairingInput = it }
            }) {
                Text(stringResource(R.string.remote_cam_paste_button))
            }
        }

        TextButton(onClick = { showManual = !showManual }) {
            Text(stringResource(R.string.remote_cam_manual_toggle))
        }

        if (showManual) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manualHost,
                    onValueChange = { manualHost = it },
                    label = { Text(stringResource(R.string.remote_cam_manual_host)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = manualPort,
                    onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.remote_cam_port_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.5f)
                )
            }
            OutlinedTextField(
                value = manualToken,
                onValueChange = { manualToken = it },
                label = { Text(stringResource(R.string.remote_cam_manual_token)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = manualRelay,
                onValueChange = { manualRelay = it },
                label = { Text(stringResource(R.string.remote_cam_manual_relay)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!isConnectedOrTrying) {
            Button(
                onClick = {
                    errorMsg = null
                    controlFeedback = null
                    val payloadToUse: RemoteCamPairingPayload? = if (pairingInput.isNotBlank()) {
                        when (val dec = receiverSource.setPairingCode(pairingInput)) {
                            is PairingDecodeResult.Valid -> dec.payload
                            is PairingDecodeResult.Invalid -> {
                                errorMsg = dec.reason
                                null
                            }
                        }
                    } else if (manualRelay.isNotBlank()) {
                        val err = RemoteCamPairing.validateRelayUrl(manualRelay)
                        if (err != null) {
                            errorMsg = err
                            null
                        } else {
                            RemoteCamPairingPayload(
                                mode = RemoteCamMode.RELAY,
                                host = "",
                                port = 0,
                                token = RemoteCamPairing.generateSessionToken(),
                                relayPullUrl = manualRelay.trim(),
                                expiresAtEpochMs = System.currentTimeMillis() + RemoteCamPairingPayload.DEFAULT_TTL_MS
                            ).also { receiverSource.setPayload(it) }
                        }
                    } else if (manualHost.isNotBlank() && manualToken.isNotBlank()) {
                        val p = manualPort.toIntOrNull()?.takeIf { it in 1..65535 }
                            ?: RemoteCamPairingPayload.DEFAULT_PORT
                        RemoteCamPairingPayload(
                            mode = RemoteCamMode.DIRECT,
                            host = manualHost.trim(),
                            port = p,
                            token = manualToken.trim(),
                            expiresAtEpochMs = System.currentTimeMillis() + RemoteCamPairingPayload.DEFAULT_TTL_MS
                        ).also { receiverSource.setPayload(it) }
                    } else {
                        errorMsg = "Paste a pairing code or enter a host IP + token / relay URL"
                        null
                    }
                    if (payloadToUse != null) {
                        scope.launch {
                            receiverSource.start().onFailure { e ->
                                errorMsg = e.message ?: "Failed to connect"
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black)
            ) {
                Text(stringResource(R.string.remote_cam_connect), fontWeight = FontWeight.Bold)
            }
        } else {
            OutlinedButton(
                onClick = { scope.launch { receiverSource.stop() } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.remote_cam_disconnect))
            }
        }

        // Connection status badge
        val badgeColor = when (connState) {
            RemoteCamConnectionState.CONNECTED -> NeonCyan
            RemoteCamConnectionState.RECONNECTING, RemoteCamConnectionState.CONNECTING -> NeonMagenta
            RemoteCamConnectionState.FAILED -> MaterialTheme.colorScheme.error
            RemoteCamConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text(
            text = buildString {
                append(connState.label)
                statusDetail?.let { append(" · ").append(it) }
            },
            color = badgeColor,
            style = MaterialTheme.typography.labelLarge
        )

        errorMsg?.let { err ->
            Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        // Live remote feed preview
        FeedPreview(
            pipeline = receiverPipeline,
            label = "Remote phone camera preview"
        )

        // Remote controls
        if (connState == RemoteCamConnectionState.CONNECTED) {
            if (receiverSource.supportsRemoteControl()) {
                Text(
                    text = stringResource(R.string.remote_cam_controls_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = NeonCyan
                )
                remoteStatus?.let { st ->
                    val batt = if (st.batteryPct in 0..100) " · Battery ${st.batteryPct}%" else ""
                    Text(
                        text = "${st.lens.label} · ${st.resolution.label} @ ${st.fps}fps · Torch ${if (st.torch) "ON" else "OFF"}$batt",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                receiverSource.sendRemoteCommand(RemoteCamCommand.SwitchLens())
                                    .onSuccess { controlFeedback = "Lens: ${it.lens.label}" }
                                    .onFailure { controlFeedback = it.message }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.remote_cam_flip_lens))
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                receiverSource.sendRemoteCommand(RemoteCamCommand.ToggleTorch())
                                    .onSuccess { controlFeedback = "Torch: ${if (it.torch) "ON" else "OFF"}" }
                                    .onFailure { controlFeedback = it.message }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.remote_cam_torch))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CameraResolution.entries.forEach { res ->
                        FilterChip(
                            selected = remoteStatus?.resolution == res,
                            onClick = {
                                scope.launch {
                                    receiverSource.sendRemoteCommand(RemoteCamCommand.SetProfile(resolution = res))
                                        .onSuccess { controlFeedback = "Quality: ${it.resolution.label}" }
                                        .onFailure { controlFeedback = it.message }
                                }
                            },
                            label = { Text(res.label) }
                        )
                    }
                }
                controlFeedback?.let {
                    Text(text = it, style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                }
            } else {
                Text(
                    text = stringResource(R.string.remote_cam_relay_oneway_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QrCodeCanvas(matrix: RemoteCamQr.Matrix, modifier: Modifier = Modifier) {
    Box(modifier = modifier.aspectRatio(1f)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val quiet = 2
            val total = matrix.size + quiet * 2
            val cell = size.minDimension / total
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix[x, y]) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset((x + quiet) * cell, (y + quiet) * cell),
                            size = Size(cell + 0.5f, cell + 0.5f)
                        )
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("VictorCam Pairing Code", text))
}

private fun readClipboard(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val item = cm.primaryClip?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}
