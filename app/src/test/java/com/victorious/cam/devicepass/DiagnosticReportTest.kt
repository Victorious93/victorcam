package com.victorious.cam.devicepass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticReportTest {

    private fun sampleBundle(summary: SelfTestSummary? = null): DiagnosticBundle {
        val profile = DeviceProfile(
            manufacturer = "Motorola",
            model = "XT2615V",
            brand = "motorola",
            device = "xt2615v",
            androidRelease = "16",
            sdkInt = 36,
            supportedAbis = listOf("arm64-v8a"),
            rootIndicatorPresent = false,
            cameraCount = 2,
            hasHardwareAvcEncoder = true,
            hasOverlayPermission = true,
            hasLanInterface = true
        )
        return DiagnosticBundle(
            appId = "com.victorious.cam",
            versionName = "0.4.0-features-3",
            versionCode = 4,
            generatedAtIsoUtc = "2026-12-20T23:30:00Z",
            profile = profile,
            summary = summary,
            compatibility = DeviceCompatMatrix.evaluate(profile)
        )
    }

    @Test
    fun redactorStripsStreamKeysTokensPathsAndMacs() {
        val dirty = """
            push rtmps://live.example.com/app/live_secret_99999
            srt://192.168.1.5:9000?streamid=secret123
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            ghp_1234567890abcdefghijklmnop
            stream_key=super_secret_val password=hunter2
            file=/storage/emulated/0/Movies/private_clip.mp4
            mac=AA:BB:CC:DD:EE:FF
        """.trimIndent()

        val clean = DiagnosticRedactor.redact(dirty)

        assertFalse(clean.contains("live_secret_99999"))
        assertFalse(clean.contains("secret123"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("ghp_1234567890"))
        assertFalse(clean.contains("super_secret_val"))
        assertFalse(clean.contains("hunter2"))
        assertFalse(clean.contains("private_clip.mp4"))
        assertFalse(clean.contains("AA:BB:CC:DD:EE:FF"))

        assertTrue(clean.contains("rtmps://[REDACTED_ENDPOINT]"))
        assertTrue(clean.contains("srt://[REDACTED_ENDPOINT]"))
        assertTrue(clean.contains("[REDACTED_TOKEN]"))
        assertTrue(clean.contains("[REDACTED_PATH]"))
        assertTrue(clean.contains("[REDACTED_MAC]"))
    }

    @Test
    fun maskIpv4MasksLastTwoOctetsSafely() {
        assertEquals("192.168.x.x", DiagnosticRedactor.maskIpv4("192.168.1.42"))
        assertEquals("10.0.x.x", DiagnosticRedactor.maskIpv4("10.0.4.9"))
        assertEquals("none", DiagnosticRedactor.maskIpv4(null))
        assertEquals("none", DiagnosticRedactor.maskIpv4("   "))
        assertEquals("[REDACTED_IP]", DiagnosticRedactor.maskIpv4("not-an-ip"))
    }

    @Test
    fun markdownPlainTextAndJsonContainExpectedSectionsAndRedactLeaks() {
        val leakyResult = SelfTestResult(
            id = "net",
            title = "Stream \"check\"",
            category = CheckCategory.NETWORK,
            status = CheckStatus.PASS,
            summary = "Endpoint rtmp://ingest.example.com/live/mySecretKey",
            details = "Path /storage/emulated/0/DCIM/secret.mp4\nline2",
            durationMs = 12L
        )
        val bundle = sampleBundle(
            summary = SelfTestSummary(results = listOf(leakyResult), totalDurationMs = 12L)
        )

        val md = DiagnosticReportBuilder.build(bundle, ReportFormat.MARKDOWN)
        assertTrue(md.contains("# VictorCam Device-Pass Diagnostic Report"))
        assertTrue(md.contains("com.victorious.cam"))
        assertTrue(md.contains("privacy testing, streaming demos, and user-owned content only"))
        assertFalse(md.contains("mySecretKey"))
        assertFalse(md.contains("secret.mp4"))

        val txt = DiagnosticReportBuilder.build(bundle, ReportFormat.PLAIN_TEXT)
        assertTrue(txt.contains("VICTORCAM DEVICE-PASS DIAGNOSTIC REPORT"))
        assertTrue(txt.contains("[PASS] Stream \"check\""))
        assertFalse(txt.contains("mySecretKey"))

        val json = DiagnosticReportBuilder.build(bundle, ReportFormat.JSON)
        assertTrue(json.startsWith("{"))
        assertTrue(json.endsWith("}"))
        assertTrue(json.contains("\"appId\": \"com.victorious.cam\""))
        assertTrue(json.contains("Stream \\\"check\\\""))
        assertTrue(json.contains("\\nline2"))
        assertFalse(json.contains("mySecretKey"))
        assertFalse(json.contains("secret.mp4"))
    }

    @Test
    fun jsonHandlesNullSelfTestSummaryCleanly() {
        val json = DiagnosticReportBuilder.build(sampleBundle(summary = null), ReportFormat.JSON)
        assertTrue(json.contains("\"selfTest\": null,"))
        assertTrue(json.contains("\"compatibility\": ["))
    }
}
