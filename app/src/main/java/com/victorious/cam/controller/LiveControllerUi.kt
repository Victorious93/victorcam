package com.victorious.cam.controller

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.victorious.cam.R
import com.victorious.cam.data.DisclosurePrefs
import kotlinx.coroutines.launch

/** Registers the main screen's feed with the live controller for as long as the screen is composed. */
@Composable
fun LiveControllerHostEffect(bindings: FeedBindings) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val ctl = LiveController.install(context)
        val host = PipelineFeedHost(bindings)
        ctl.attach(host)
        onDispose { ctl.detach(host) }
    }
}

/** Main-screen section: permission flow, start/stop of the floating controller, and the five quick presets. */
@Composable
fun LiveControllerCard() {
    val context = LocalContext.current
    val ctl = remember { LiveController.install(context) }
    val state by ctl.state.collectAsState()
    val scope = rememberCoroutineScope()
    val accepted = remember { DisclosurePrefs(context).hasAccepted() }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var notifGranted by remember { mutableStateOf(notificationsAllowed(context)) }
    var serviceOn by remember { mutableStateOf(LiveControllerService.running) }

    LifecycleResumeEffect(Unit) {
        overlayGranted = Settings.canDrawOverlays(context)
        notifGranted = notificationsAllowed(context)
        serviceOn = LiveControllerService.running
        // Coming back from the permission screen: let a running service add the bubble now.
        if (serviceOn && overlayGranted) LiveControllerService.start(context)
        onPauseOrDispose { }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifGranted = it }

    val step = ControllerSetup.nextStep(accepted, overlayGranted, notifGranted)

    Text(stringResource(R.string.ctl_card_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.ctl_card_body), style = MaterialTheme.typography.bodySmall)
    Text(ControllerLabels.statusLine(state), style = MaterialTheme.typography.bodySmall)
    state.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

    when (step) {
        SetupStep.GRANT_OVERLAY -> {
            Text(stringResource(R.string.ctl_overlay_why), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.ctl_overlay_grant)) }
        }
        SetupStep.ALLOW_NOTIFICATIONS -> {
            if (Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(
                    onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.ctl_notif_grant)) }
            }
        }
        else -> Unit
    }

    Button(
        onClick = {
            if (serviceOn) LiveControllerService.stop(context) else LiveControllerService.start(context)
            serviceOn = !serviceOn
        },
        enabled = ControllerSetup.canStartService(accepted),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(if (serviceOn) R.string.ctl_hide_controller else R.string.ctl_show_controller))
    }
    Text(stringResource(R.string.ctl_tile_hint), style = MaterialTheme.typography.bodySmall)

    Text(stringResource(R.string.ctl_presets), style = MaterialTheme.typography.titleSmall)
    for (i in 0 until QuickPresetBook.SLOT_COUNT) {
        val preset = state.presets.getOrNull(i)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                "${i + 1}. " + (preset?.name ?: stringResource(R.string.ctl_slot_empty_short)),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(onClick = { scope.launch { ctl.saveSlot(i) } }) { Text(stringResource(R.string.ctl_save)) }
            OutlinedButton(
                onClick = { ctl.dispatch(ControlIntent.ApplySlot(i)) },
                enabled = preset != null
            ) { Text(stringResource(R.string.ctl_load)) }
            OutlinedButton(
                onClick = { scope.launch { ctl.clearSlot(i) } },
                enabled = preset != null
            ) { Text(stringResource(R.string.ctl_clear)) }
        }
    }
}

private fun notificationsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
