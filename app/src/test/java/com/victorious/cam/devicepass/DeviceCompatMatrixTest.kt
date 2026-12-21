package com.victorious.cam.devicepass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCompatMatrixTest {

    private fun motoGPlay2026(
        overlay: Boolean = true,
        lan: Boolean = true,
        hwAvc: Boolean = true,
        cameras: Int = 2
    ) = DeviceProfile(
        manufacturer = "Motorola",
        model = "Moto G Play 2026",
        brand = "motorola",
        device = "xt2615v",
        androidRelease = "16",
        sdkInt = 36,
        supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        rootIndicatorPresent = false,
        cameraCount = cameras,
        hasHardwareAvcEncoder = hwAvc,
        hasOverlayPermission = overlay,
        hasLanInterface = lan
    )

    @Test
    fun tierForSdkCoversApi26Through36Plus() {
        assertNull(DeviceCompatMatrix.tierForSdk(25))
        assertEquals("api_26_28", DeviceCompatMatrix.tierForSdk(26)?.id)
        assertEquals("api_29_30", DeviceCompatMatrix.tierForSdk(30)?.id)
        assertEquals("api_31_32", DeviceCompatMatrix.tierForSdk(31)?.id)
        assertEquals("api_33_34", DeviceCompatMatrix.tierForSdk(34)?.id)
        assertEquals("api_35", DeviceCompatMatrix.tierForSdk(35)?.id)
        assertEquals("api_36_plus", DeviceCompatMatrix.tierForSdk(36)?.id)
        assertEquals("api_36_plus", DeviceCompatMatrix.tierForSdk(38)?.id)
    }

    @Test
    fun stockAndroid16DeviceSupportsAllStockPathsAndMarksRootUnsupported() {
        val evals = DeviceCompatMatrix.evaluate(motoGPlay2026()).associateBy { it.path }

        assertEquals(FeaturePath.entries.size, evals.size)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.STOCK_CAMERA_INTENT]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.LIVE_FEED_CAPTURE]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.STREAM_OUT]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.PHONE_CAMERA_PIP]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.EFFECTS_ENGINE]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.LIVE_CONTROLLER]?.level)
        assertEquals(SupportLevel.SUPPORTED, evals[FeaturePath.SCRCPY_BRIDGE]?.level)
        assertEquals(SupportLevel.UNSUPPORTED, evals[FeaturePath.ROOT_LSPOSED_HOOK]?.level)
    }

    @Test
    fun rootedDeviceMarksRootPathAsNeedsSetupWithKycWarning() {
        val onePlus7T = motoGPlay2026().copy(
            manufacturer = "OnePlus",
            model = "HD1905",
            sdkInt = 30,
            androidRelease = "11",
            rootIndicatorPresent = true
        )
        val rootEval = DeviceCompatMatrix.evaluate(onePlus7T)
            .first { it.path == FeaturePath.ROOT_LSPOSED_HOOK }

        assertEquals(SupportLevel.NEEDS_SETUP, rootEval.level)
        assertTrue(rootEval.note.contains("KYC/banking gate", ignoreCase = true))
    }

    @Test
    fun missingHardwareOrPermissionsDegradeGracefully() {
        val degraded = motoGPlay2026(overlay = false, lan = false, hwAvc = false, cameras = 0)
            .copy(supportedAbis = listOf("armeabi-v7a"))
        val evals = DeviceCompatMatrix.evaluate(degraded).associateBy { it.path }

        assertEquals(SupportLevel.PARTIAL, evals[FeaturePath.LIVE_FEED_CAPTURE]?.level)
        assertEquals(SupportLevel.PARTIAL, evals[FeaturePath.STREAM_OUT]?.level)
        assertEquals(SupportLevel.UNSUPPORTED, evals[FeaturePath.PHONE_CAMERA_PIP]?.level)
        assertEquals(SupportLevel.PARTIAL, evals[FeaturePath.EFFECTS_ENGINE]?.level)
        assertEquals(SupportLevel.NEEDS_SETUP, evals[FeaturePath.LIVE_CONTROLLER]?.level)
    }

    @Test
    fun belowMinSdkMarksAllPathsUnsupported() {
        val legacy = motoGPlay2026().copy(sdkInt = 24, androidRelease = "7.0")
        val evals = DeviceCompatMatrix.evaluate(legacy)
        assertTrue(evals.all { it.level == SupportLevel.UNSUPPORTED })
    }

    @Test
    fun displayNameAvoidsDuplicateManufacturerPrefix() {
        val deduped = motoGPlay2026().copy(manufacturer = "Samsung", model = "Samsung SM-S918U")
        assertEquals("Samsung SM-S918U", deduped.displayName)
        assertNotNull(DeviceCompatMatrix.referenceDevices.firstOrNull { it.modelCode.contains("XT2615V") })
    }
}
