package com.victorious.cam.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.victorious.cam.R
import com.victorious.cam.devicepass.AndroidDeviceProbes
import com.victorious.cam.devicepass.CheckStatus
import com.victorious.cam.devicepass.DeviceCompatMatrix
import com.victorious.cam.devicepass.DeviceProfile
import com.victorious.cam.devicepass.DiagnosticBundle
import com.victorious.cam.devicepass.DiagnosticReportBuilder
import com.victorious.cam.devicepass.OverallVerdict
import com.victorious.cam.devicepass.ReportFormat
import com.victorious.cam.devicepass.SelfTestResult
import com.victorious.cam.devicepass.SelfTestRunState
import com.victorious.cam.devicepass.SelfTestRunner
import com.victorious.cam.devicepass.SupportLevel
import kotlinx.coroutines.launch

private val NeonCyan = Color(0xFF00E5FF)
private val NeonMagenta = Color(0xFFFF2BD6)
private val StatusPass = Color(0xFF00E676)
private val StatusWarn = Color(0xFFFFC107)
private val StatusFail = Color(0xFFFF5252)
private val StatusMuted = Color(0xFF90A4AE)

@Composable
fun DevicePassScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var profile by remember { mutableStateOf(AndroidDeviceProbes.collectDeviceProfile(context)) }
    val compatibility = remember(profile) { DeviceCompatMatrix.evaluate(profile) }
    val currentTier = remember(profile) { DeviceCompatMatrix.tierForSdk(profile.sdkInt) }

    val runner = remember {
        SelfTestRunner(checks = AndroidDeviceProbes.defaultChecks(context))
    }
    val runState by runner.state.collectAsState()

    var selectedFormat by remember { mutableStateOf(ReportFormat.MARKDOWN) }
    var showApiTiers by remember { mutableStateOf(false) }
    var copyFeedback by remember { mutableStateOf<String?>(null) }

    val completedSummary = (runState as? SelfTestRunState.Completed)?.summary
    val versionMeta = remember(context) { readAppVersion(context) }

    val reportText = remember(profile, completedSummary, compatibility, selectedFormat, versionMeta) {
        DiagnosticReportBuilder.build(
            DiagnosticBundle(
                appId = context.packageName,
                versionName = versionMeta.first,
                versionCode = versionMeta.second,
                profile = profile,
                summary = completedSummary,
                compatibility = compatibility
            ),
            format = selectedFormat
        )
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
            OutlinedButton(onClick = onBack) {
                Text(stringResource(R.string.device_pass_back))
            }
            Text(
                text = stringResource(R.string.device_pass_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
        }

        Text(
            text = stringResource(R.string.device_pass_disclosure),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        DeviceProfileCard(profile = profile, tierLabel = currentTier?.label)

        // Self-test runner card
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.device_pass_selftest_heading),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        enabled = runState !is SelfTestRunState.Running,
                        onClick = {
                            copyFeedback = null
                            scope.launch {
                                runner.runAll()
                                profile = AndroidDeviceProbes.collectDeviceProfile(context)
                            }
                        }
                    ) {
                        Text(
                            if (runState is SelfTestRunState.Running) {
                                stringResource(R.string.device_pass_running)
                            } else {
                                stringResource(R.string.device_pass_run_all)
                            }
                        )
                    }
                }

                when (val state = runState) {
                    SelfTestRunState.Idle -> {
                        Text(
                            text = stringResource(R.string.device_pass_idle_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    is SelfTestRunState.Running -> {
                        val progress = if (state.totalChecks > 0) {
                            state.completed.size.toFloat() / state.totalChecks.toFloat()
                        } else 0f
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(
                                R.string.device_pass_running_check,
                                state.completed.size + 1,
                                state.totalChecks,
                                state.currentCheckTitle
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        for (result in state.completed) {
                            SelfTestResultRow(result)
                        }
                    }

                    is SelfTestRunState.Completed -> {
                        val summary = state.summary
                        val verdictColor = when (summary.verdict) {
                            OverallVerdict.READY -> StatusPass
                            OverallVerdict.READY_WITH_WARNINGS -> StatusWarn
                            OverallVerdict.ATTENTION_REQUIRED -> StatusFail
                            OverallVerdict.EMPTY -> StatusMuted
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(text = summary.verdict.name, color = verdictColor)
                            Text(
                                text = "${summary.passCount} PASS · ${summary.warnCount} WARN · ${summary.failCount} FAIL · ${summary.totalDurationMs} ms",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        HorizontalDivider()
                        for (result in summary.results) {
                            SelfTestResultRow(result)
                        }
                    }
                }
            }
        }

        // Compatibility Matrix card
        Card(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, NeonMagenta.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.device_pass_compat_heading),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(onClick = { showApiTiers = !showApiTiers }) {
                        Text(
                            if (showApiTiers) {
                                stringResource(R.string.device_pass_hide_tiers)
                            } else {
                                stringResource(R.string.device_pass_show_tiers)
                            }
                        )
                    }
                }

                for (ev in compatibility) {
                    val levelColor = when (ev.level) {
                        SupportLevel.SUPPORTED -> StatusPass
                        SupportLevel.PARTIAL -> StatusWarn
                        SupportLevel.NEEDS_SETUP -> NeonCyan
                        SupportLevel.UNSUPPORTED -> StatusMuted
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ev.path.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            StatusPill(text = ev.level.name, color = levelColor)
                        }
                        Text(
                            text = ev.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (showApiTiers) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = stringResource(R.string.device_pass_api_tiers_heading),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    for (tier in DeviceCompatMatrix.apiTiers) {
                        val isCurrent = tier.matches(profile.sdkInt)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = if (isCurrent) {
                                NeonCyan.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = if (isCurrent) "${tier.label} (This device)" else tier.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = tier.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Export Diagnostic Report card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.device_pass_export_heading),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.device_pass_export_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (fmt in ReportFormat.entries) {
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = {
                                selectedFormat = fmt
                                copyFeedback = null
                            },
                            label = { Text(fmt.label) }
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(10.dp)
                ) {
                    Text(
                        text = reportText.take(900) + if (reportText.length > 900) "\n…" else "",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clip?.setPrimaryClip(
                                ClipData.newPlainText("VictorCam Diagnostic Report", reportText)
                            )
                            copyFeedback = context.getString(R.string.device_pass_copied, selectedFormat.label)
                        }
                    ) {
                        Text(stringResource(R.string.device_pass_copy))
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "VictorCam Device-Pass Report (${profile.displayName})")
                                putExtra(Intent.EXTRA_TEXT, reportText)
                            }
                            context.startActivity(
                                Intent.createChooser(
                                    sendIntent,
                                    context.getString(R.string.device_pass_share_chooser)
                                )
                            )
                        }
                    ) {
                        Text(stringResource(R.string.device_pass_share))
                    }
                }

                copyFeedback?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = NeonCyan
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DeviceProfileCard(profile: DeviceProfile, tierLabel: String?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.device_pass_profile_heading),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${profile.displayName} (${profile.brand}/${profile.device})",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Android ${profile.androidRelease} (API ${profile.sdkInt}) · ABI: ${profile.primaryAbi}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Tier: ${tierLabel ?: "Unsupported (< API 26)"} · Mode: ${if (profile.rootIndicatorPresent) "Root indicator present" else "Stock (non-root)"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SelfTestResultRow(result: SelfTestResult) {
    val pillColor = when (result.status) {
        CheckStatus.PASS -> StatusPass
        CheckStatus.WARN -> StatusWarn
        CheckStatus.FAIL -> StatusFail
        CheckStatus.SKIP -> StatusMuted
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = result.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            StatusPill(text = "${result.status.name} · ${result.durationMs}ms", color = pillColor)
        }
        Text(
            text = result.summary,
            style = MaterialTheme.typography.bodySmall
        )
        if (result.details.isNotBlank()) {
            Text(
                text = result.details,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun readAppVersion(context: Context): Pair<String, Int> = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode.toInt()
    } else {
        @Suppress("DEPRECATION")
        info.versionCode
    }
    (info.versionName ?: "dev") to code
} catch (_: Exception) {
    "dev" to 0
}
