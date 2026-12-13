package com.victorious.cam.xposed

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KycSdkDetectorTest {

    @Before
    fun reset() {
        HookGate.resetToSafeDefaults()
    }

    /** Fake dex: a header-ish prefix, then type descriptors as they appear in the string table. */
    private fun fakeDex(vararg descriptors: String): ByteArray =
        ("dex\n035\u0000" + descriptors.joinToString("\u0000") { "L" + it + ";" } + "\u0000")
            .toByteArray(Charsets.US_ASCII)

    private fun apk(vararg entries: Pair<String, ByteArray>): File {
        val f = File.createTempFile("victorcam-test", ".apk")
        f.deleteOnExit()
        ZipOutputStream(f.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return f
    }

    @Test
    fun findsOnfidoDescriptor() {
        val dex = fakeDex("com/example/dating/MainActivity", "com/onfido/android/sdk/capture/Onfido")
        assertEquals("Onfido", KycSdkDetector.findInDex(dex)?.vendor)
    }

    @Test
    fun findsNestedPrefixes() {
        assertEquals("Stripe Identity",
            KycSdkDetector.findInDex(fakeDex("com/stripe/android/identity/IdentityVerificationSheet"))?.vendor)
        assertEquals("Regula",
            KycSdkDetector.findInDex(fakeDex("com/regula/documentreader/api/DocumentReader"))?.vendor)
    }

    @Test
    fun ignoresLookalikes() {
        // Stripe payments alone, a "com.onfidoish" package and a plain camera app are not KYC SDKs.
        val dex = fakeDex(
            "com/stripe/android/PaymentConfiguration",
            "com/onfidoish/app/Main",
            "com/example/camera/Preview",
            "androidx/camera/core/ImageCapture"
        )
        assertNull(KycSdkDetector.findInDex(dex))
    }

    @Test
    fun everySignatureIsDetectable() {
        for (sig in KycSdkDetector.SIGNATURES) {
            val path = sig.packagePrefix.replace('.', '/') + "/Probe"
            assertEquals(sig.packagePrefix, KycSdkDetector.findInDex(fakeDex(path))?.packagePrefix)
        }
    }

    @Test
    fun scansSecondaryDexInApk() {
        val f = apk(
            "classes.dex" to fakeDex("com/example/shop/Main"),
            "classes2.dex" to fakeDex("com/jumio/sdk/JumioSDK"),
            "res/raw/readme.txt" to "Lcom/onfido/".toByteArray()
        )
        val result = KycSdkDetector.scanApks(listOf(f.path))
        assertTrue(result is KycSdkDetector.Result.Found)
        assertEquals("Jumio", (result as KycSdkDetector.Result.Found).vendor)
        assertTrue(result.refused)
    }

    @Test
    fun scansSplitApks() {
        val base = apk("classes.dex" to fakeDex("com/example/shop/Main"))
        val split = apk("classes.dex" to fakeDex("com/sumsub/sns/core/SNSMobileSDK"))
        val result = KycSdkDetector.scanApks(listOf(base.path, split.path))
        assertEquals("Sumsub", (result as KycSdkDetector.Result.Found).vendor)
    }

    @Test
    fun nonDexEntriesAreIgnored() {
        val f = apk(
            "classes.dex" to fakeDex("com/example/cam/Main"),
            "assets/classes.dex" to fakeDex("com/onfido/Hidden"),
            "res/raw/notes.txt" to "Lcom/jumio/".toByteArray()
        )
        assertEquals(KycSdkDetector.Result.Clean, KycSdkDetector.scanApks(listOf(f.path)))
        assertFalse(KycSdkDetector.isDexName("assets/classes.dex"))
        assertTrue(KycSdkDetector.isDexName("classes12.dex"))
    }

    @Test
    fun unreadableIsRefused() {
        assertTrue(KycSdkDetector.scanApks(emptyList()).refused)
        assertTrue(KycSdkDetector.scanApks(listOf("/nonexistent/base.apk")).refused)
        val notZip = File.createTempFile("victorcam-bad", ".apk").apply {
            writeText("not a zip"); deleteOnExit()
        }
        val r = KycSdkDetector.scanApks(listOf(notZip.path))
        assertTrue(r is KycSdkDetector.Result.Unreadable)
        assertTrue(r.describe().contains("fail-closed"))
    }

    @Test
    fun gateEvaluateRefusesEmbeddedSdkAndRemembers() {
        HookGate.masterEnabled = true
        HookGate.optedInPackages = setOf("com.example.dating")
        val d = HookGate.evaluate("com.example.dating", listOf("x")) {
            KycSdkDetector.Result.Found("Onfido", "com.onfido")
        }
        assertFalse(d.allowed)
        assertTrue(d.reason.contains("Onfido"))
        // Remembered: the per-frame check now refuses too, and no rescan is needed.
        assertFalse(HookGate.canHook("com.example.dating"))
        var scanned = false
        assertFalse(HookGate.evaluate("com.example.dating", listOf("x")) {
            scanned = true; KycSdkDetector.Result.Clean
        }.allowed)
        assertFalse(scanned)
    }

    @Test
    fun gateEvaluateAllowsCleanOptedInApp() {
        HookGate.masterEnabled = true
        HookGate.optedInPackages = setOf("com.example.camera.demo")
        val d = HookGate.evaluate("com.example.camera.demo", listOf("x")) { KycSdkDetector.Result.Clean }
        assertTrue(d.allowed)
        assertTrue(HookGate.canHook("com.example.camera.demo"))
    }

    @Test
    fun gateEvaluateChecksCheapRulesBeforeScanning() {
        var scans = 0
        val scan: (List<String>) -> KycSdkDetector.Result = { scans++; KycSdkDetector.Result.Clean }
        assertFalse(HookGate.evaluate("com.example.cam", listOf("x"), scan).allowed) // master off
        HookGate.masterEnabled = true
        HookGate.optedInPackages = setOf("com.chase.sig.android")
        val denied = HookGate.evaluate("com.chase.sig.android", listOf("x"), scan)
        assertFalse(denied.allowed)
        assertTrue(denied.reason.startsWith("denylist"))
        assertFalse(HookGate.evaluate("com.not.opted", listOf("x"), scan).allowed)
        assertEquals(0, scans)
    }

    @Test
    fun gateEvaluateFailsClosedWithoutApkPaths() {
        HookGate.masterEnabled = true
        HookGate.optedInPackages = setOf("com.example.cam")
        val d = HookGate.evaluate("com.example.cam", emptyList())
        assertFalse(d.allowed)
        assertTrue(d.reason.contains("fail-closed"))
    }

    @Test
    fun resetClearsSdkRefusals() {
        HookGate.masterEnabled = true
        HookGate.optedInPackages = setOf("com.example.dating")
        HookGate.evaluate("com.example.dating", listOf("x")) { KycSdkDetector.Result.Found("Jumio", "com.jumio") }
        HookGate.resetToSafeDefaults()
        assertTrue(HookGate.sdkRefused.isEmpty())
    }
}
