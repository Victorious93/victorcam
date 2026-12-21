package com.victorious.cam.devicepass

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Output format for exported diagnostic bundles. */
enum class ReportFormat(val label: String, val mimeType: String, val fileExtension: String) {
    MARKDOWN("Markdown", "text/markdown", "md"),
    PLAIN_TEXT("Plain Text", "text/plain", "txt"),
    JSON("JSON", "application/json", "json")
}

/**
 * Strips secrets, stream keys, personal storage paths, MAC addresses, and masks private IPs
 * so diagnostic reports are safe to paste into issues or chats.
 */
object DiagnosticRedactor {
    private val streamUrlWithSecret = Regex(
        """(?i)(rtmps?|srt|rtsp)://[^\s"'\\]+"""
    )
    private val bearerOrToken = Regex(
        """(?i)(bearer\s+[A-Za-z0-9._\-]+|gh[pousr]_[A-Za-z0-9]{10,}|github_pat_[A-Za-z0-9_]{10,})"""
    )
    private val keyValueSecret = Regex(
        """(?i)(password|passwd|secret|token|stream[_-]?key|api[_-]?key)\s*[:=]\s*[^\s,;"]+"""
    )
    private val personalStoragePath = Regex(
        """(/(?:storage/emulated/\d+|sdcard|data/user/\d+|Users/[^/\s]+|home/[^/\s]+)/[^\s,;"\\]*)"""
    )
    private val macAddress = Regex(
        """(?i)\b([0-9a-f]{2}:){5}[0-9a-f]{2}\b"""
    )

    fun redact(raw: String): String {
        if (raw.isEmpty()) return raw
        var out = raw
        out = streamUrlWithSecret.replace(out) { match ->
            val scheme = match.groupValues[1].lowercase()
            "$scheme://[REDACTED_ENDPOINT]"
        }
        out = bearerOrToken.replace(out, "[REDACTED_TOKEN]")
        out = keyValueSecret.replace(out) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
        out = personalStoragePath.replace(out, "[REDACTED_PATH]")
        out = macAddress.replace(out, "[REDACTED_MAC]")
        return out
    }

    /** Masks the last two octets of an IPv4 address (e.g. 192.168.1.42 -> 192.168.x.x). */
    fun maskIpv4(address: String?): String {
        if (address.isNullOrBlank()) return "none"
        val parts = address.trim().split('.')
        if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 }) {
            return "[REDACTED_IP]"
        }
        return "${parts[0]}.${parts[1]}.x.x"
    }
}

/** Input bundle for [DiagnosticReportBuilder]. */
data class DiagnosticBundle(
    val appId: String = "com.victorious.cam",
    val versionName: String,
    val versionCode: Int,
    val generatedAtIsoUtc: String = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC)),
    val profile: DeviceProfile,
    val summary: SelfTestSummary?,
    val compatibility: List<FeatureEvaluation>
)

/** Formats a privacy-safe diagnostic bundle as Markdown, Plain Text, or JSON. */
object DiagnosticReportBuilder {
    private const val DISCLOSURE =
        "VictorCam is for privacy testing, streaming demos, and user-owned content only."

    fun build(bundle: DiagnosticBundle, format: ReportFormat): String {
        val raw = when (format) {
            ReportFormat.MARKDOWN -> toMarkdown(bundle)
            ReportFormat.PLAIN_TEXT -> toPlainText(bundle)
            ReportFormat.JSON -> toJson(bundle)
        }
        return DiagnosticRedactor.redact(raw)
    }

    private fun toMarkdown(b: DiagnosticBundle): String = buildString {
        appendLine("# VictorCam Device-Pass Diagnostic Report")
        appendLine()
        appendLine("- **Package:** ${b.appId}")
        appendLine("- **Version:** ${b.versionName} (${b.versionCode})")
        appendLine("- **Generated (UTC):** ${b.generatedAtIsoUtc}")
        appendLine("- **Disclosure:** $DISCLOSURE")
        appendLine()
        appendLine("## Device Profile")
        appendLine("- **Device:** ${b.profile.displayName} (${b.profile.brand}/${b.profile.device})")
        appendLine("- **Android:** ${b.profile.androidRelease} (API ${b.profile.sdkInt})")
        appendLine("- **ABIs:** ${b.profile.supportedAbis.joinToString(", ").ifEmpty { "unknown" }}")
        appendLine("- **Mode:** ${if (b.profile.rootIndicatorPresent) "Root indicator present (optional root path available)" else "Stock (non-root)"}")
        appendLine("- **API Tier:** ${DeviceCompatMatrix.tierForSdk(b.profile.sdkInt)?.label ?: "Unsupported (< API 26)"}")
        appendLine()
        appendLine("## Self-Test Results")
        if (b.summary == null) {
            appendLine("_Self-test suite has not been run yet._")
        } else {
            appendLine(
                "- **Verdict:** ${b.summary.verdict} — " +
                    "${b.summary.passCount} PASS, ${b.summary.warnCount} WARN, " +
                    "${b.summary.failCount} FAIL, ${b.summary.skipCount} SKIP " +
                    "(${b.summary.passRatePercent}% pass rate, ${b.summary.totalDurationMs} ms)"
            )
            appendLine()
            appendLine("| Check | Status | Latency | Summary |")
            appendLine("|---|---|---|---|")
            for (r in b.summary.results) {
                val detailSuffix = if (r.details.isNotBlank()) " — ${r.details}" else ""
                val safeCell = ("${r.summary}$detailSuffix").replace("|", "/").replace("\n", " ")
                appendLine("| ${r.title} | ${r.status} | ${r.durationMs} ms | $safeCell |")
            }
        }
        appendLine()
        appendLine("## Compatibility Matrix (Current Device)")
        appendLine("| Path | Support | Notes |")
        appendLine("|---|---|---|")
        for (ev in b.compatibility) {
            val safeNote = ev.note.replace("|", "/").replace("\n", " ")
            appendLine("| ${ev.path.label} | ${ev.level} | $safeNote |")
        }
    }.trimEnd()

    private fun toPlainText(b: DiagnosticBundle): String = buildString {
        appendLine("VICTORCAM DEVICE-PASS DIAGNOSTIC REPORT")
        appendLine("=======================================")
        appendLine("Package:   ${b.appId}")
        appendLine("Version:   ${b.versionName} (${b.versionCode})")
        appendLine("Generated: ${b.generatedAtIsoUtc}")
        appendLine("Notice:    $DISCLOSURE")
        appendLine()
        appendLine("[DEVICE PROFILE]")
        appendLine("Device:    ${b.profile.displayName} (${b.profile.brand}/${b.profile.device})")
        appendLine("Android:   ${b.profile.androidRelease} (API ${b.profile.sdkInt})")
        appendLine("ABIs:      ${b.profile.supportedAbis.joinToString(", ").ifEmpty { "unknown" }}")
        appendLine("Mode:      ${if (b.profile.rootIndicatorPresent) "Root indicator present" else "Stock (non-root)"}")
        appendLine()
        appendLine("[SELF-TEST RESULTS]")
        if (b.summary == null) {
            appendLine("Not run yet.")
        } else {
            appendLine(
                "Verdict: ${b.summary.verdict} " +
                    "(PASS=${b.summary.passCount}, WARN=${b.summary.warnCount}, " +
                    "FAIL=${b.summary.failCount}, SKIP=${b.summary.skipCount}, " +
                    "total=${b.summary.totalDurationMs}ms)"
            )
            for (r in b.summary.results) {
                appendLine("- [${r.status}] ${r.title} (${r.durationMs}ms): ${r.summary}")
                if (r.details.isNotBlank()) {
                    appendLine("    ${r.details}")
                }
            }
        }
        appendLine()
        appendLine("[COMPATIBILITY MATRIX]")
        for (ev in b.compatibility) {
            appendLine("- [${ev.level}] ${ev.path.label}: ${ev.note}")
        }
    }.trimEnd()

    private fun toJson(b: DiagnosticBundle): String = buildString {
        appendLine("{")
        appendLine("  \"appId\": ${q(b.appId)},")
        appendLine("  \"versionName\": ${q(b.versionName)},")
        appendLine("  \"versionCode\": ${b.versionCode},")
        appendLine("  \"generatedAtUtc\": ${q(b.generatedAtIsoUtc)},")
        appendLine("  \"disclosure\": ${q(DISCLOSURE)},")
        appendLine("  \"device\": {")
        appendLine("    \"displayName\": ${q(b.profile.displayName)},")
        appendLine("    \"manufacturer\": ${q(b.profile.manufacturer)},")
        appendLine("    \"model\": ${q(b.profile.model)},")
        appendLine("    \"brand\": ${q(b.profile.brand)},")
        appendLine("    \"device\": ${q(b.profile.device)},")
        appendLine("    \"androidRelease\": ${q(b.profile.androidRelease)},")
        appendLine("    \"sdkInt\": ${b.profile.sdkInt},")
        appendLine("    \"supportedAbis\": [${b.profile.supportedAbis.joinToString(", ") { q(it) }}],")
        appendLine("    \"rootIndicatorPresent\": ${b.profile.rootIndicatorPresent},")
        appendLine("    \"apiTier\": ${q(DeviceCompatMatrix.tierForSdk(b.profile.sdkInt)?.id ?: "unsupported")}")
        appendLine("  },")
        if (b.summary == null) {
            appendLine("  \"selfTest\": null,")
        } else {
            appendLine("  \"selfTest\": {")
            appendLine("    \"verdict\": ${q(b.summary.verdict.name)},")
            appendLine("    \"passCount\": ${b.summary.passCount},")
            appendLine("    \"warnCount\": ${b.summary.warnCount},")
            appendLine("    \"failCount\": ${b.summary.failCount},")
            appendLine("    \"skipCount\": ${b.summary.skipCount},")
            appendLine("    \"passRatePercent\": ${b.summary.passRatePercent},")
            appendLine("    \"totalDurationMs\": ${b.summary.totalDurationMs},")
            appendLine("    \"results\": [")
            b.summary.results.forEachIndexed { idx, r ->
                val comma = if (idx < b.summary.results.lastIndex) "," else ""
                appendLine(
                    "      {\"id\": ${q(r.id)}, \"title\": ${q(r.title)}, " +
                        "\"category\": ${q(r.category.name)}, \"status\": ${q(r.status.name)}, " +
                        "\"durationMs\": ${r.durationMs}, \"summary\": ${q(r.summary)}, " +
                        "\"details\": ${q(r.details)}}$comma"
                )
            }
            appendLine("    ]")
            appendLine("  },")
        }
        appendLine("  \"compatibility\": [")
        b.compatibility.forEachIndexed { idx, ev ->
            val comma = if (idx < b.compatibility.lastIndex) "," else ""
            appendLine(
                "    {\"path\": ${q(ev.path.name)}, \"label\": ${q(ev.path.label)}, " +
                    "\"level\": ${q(ev.level.name)}, \"note\": ${q(ev.note)}}$comma"
            )
        }
        appendLine("  ]")
        append("}")
    }

    private fun q(value: String): String {
        val safe = DiagnosticRedactor.redact(value)
        val escaped = buildString(safe.length + 2) {
            append('"')
            for (ch in safe) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) {
                        append(String.format("\\u%04x", ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
            append('"')
        }
        return escaped
    }
}
