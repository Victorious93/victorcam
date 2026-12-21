package com.victorious.cam.devicepass

/** Hardware and OS profile of a tested Android device. Pure Kotlin (JVM-testable). */
data class DeviceProfile(
    val manufacturer: String,
    val model: String,
    val brand: String,
    val device: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val rootIndicatorPresent: Boolean = false,
    val cameraCount: Int = 0,
    val hasHardwareAvcEncoder: Boolean = true,
    val hasOverlayPermission: Boolean = false,
    val hasLanInterface: Boolean = false
) {
    val displayName: String
        get() {
            val mfr = manufacturer.trim()
            val mdl = model.trim()
            return if (mfr.isNotEmpty() && !mdl.startsWith(mfr, ignoreCase = true)) {
                "$mfr $mdl"
            } else {
                mdl.ifEmpty { "Unknown Android Device" }
            }
        }

    val primaryAbi: String
        get() = supportedAbis.firstOrNull()?.ifBlank { "unknown" } ?: "unknown"

    val is64Bit: Boolean
        get() = supportedAbis.any { it.contains("64") }
}

/** VictorCam feature paths tracked in the compatibility matrix. */
enum class FeaturePath(val label: String, val requiresRoot: Boolean = false) {
    STOCK_CAMERA_INTENT("Stock Camera Intent (Photo + Video + AAC)"),
    LIVE_FEED_CAPTURE("Live Feed Capture & MediaStore Export"),
    STREAM_OUT("Stream-Out (RTMP/SRT/RTSP + Local MJPEG)"),
    PHONE_CAMERA_PIP("Phone Camera Source + Two-Layer PiP"),
    EFFECTS_ENGINE("On-Device Effects (Blur / Filters / LUTs / Framing)"),
    LIVE_CONTROLLER("Live Controller (Bubble + QS Tile + Notification)"),
    SCRCPY_BRIDGE("scrcpy Desktop Bridge (ADB)"),
    ROOT_LSPOSED_HOOK("Optional Root / LSPosed Camera2 Hook + KYC Gate", requiresRoot = true)
}

/** Support level for a given feature on a device or API tier. */
enum class SupportLevel {
    SUPPORTED,
    PARTIAL,
    NEEDS_SETUP,
    UNSUPPORTED
}

/** Evaluation of a single [FeaturePath] against a [DeviceProfile]. */
data class FeatureEvaluation(
    val path: FeaturePath,
    val level: SupportLevel,
    val note: String
)

/** Android API level tier for the static compatibility matrix. */
data class ApiTier(
    val id: String,
    val label: String,
    val minSdk: Int,
    val maxSdk: Int?,
    val notes: String,
    val pathSupport: Map<FeaturePath, SupportLevel>
) {
    fun matches(sdkInt: Int): Boolean {
        val aboveMin = sdkInt >= minSdk
        val belowMax = maxSdk == null || sdkInt <= maxSdk
        return aboveMin && belowMax
    }
}

/** Known fleet reference devices tracked for device-pass verification. */
data class ReferenceDevice(
    val name: String,
    val modelCode: String,
    val androidLabel: String,
    val modeLabel: String,
    val verificationStatus: String
)

/**
 * Evaluates VictorCam feature compatibility across Android API 26..36+ and against the current device.
 */
object DeviceCompatMatrix {
    const val MIN_SUPPORTED_SDK = 26

    val apiTiers: List<ApiTier> = listOf(
        ApiTier(
            id = "api_26_28",
            label = "Android 8.0–9 (API 26–28)",
            minSdk = 26,
            maxSdk = 28,
            notes = "Baseline minSdk. Legacy storage permissions; MediaCodec SW/HW heuristic uses codec prefix.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.PARTIAL,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        ),
        ApiTier(
            id = "api_29_30",
            label = "Android 10–11 (API 29–30)",
            minSdk = 29,
            maxSdk = 30,
            notes = "Scoped storage & MediaCodecInfo.isSoftwareOnly available. Strong baseline for rooted OnePlus 7T / crDroid.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        ),
        ApiTier(
            id = "api_31_32",
            label = "Android 12–12L (API 31–32)",
            minSdk = 31,
            maxSdk = 32,
            notes = "Foreground service start restrictions apply; CameraX 1.4 and LiteRT segmentation fully supported.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        ),
        ApiTier(
            id = "api_33_34",
            label = "Android 13–14 (API 33–34)",
            minSdk = 33,
            maxSdk = 34,
            notes = "Requires POST_NOTIFICATIONS + granular READ_MEDIA_* permissions; Android 14 enforces typed FGS declarations.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        ),
        ApiTier(
            id = "api_35",
            label = "Android 15 (API 35)",
            minSdk = 35,
            maxSdk = 35,
            notes = "Current targetSdk/compileSdk. 16 KB page-aligned LiteRT bundled; typed FGS (dataSync/microphone/specialUse) declared.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        ),
        ApiTier(
            id = "api_36_plus",
            label = "Android 16+ (API 36+)",
            minSdk = 36,
            maxSdk = null,
            notes = "Target stock daily-driver tier (e.g. Moto G Play 2026 XT2615V). Verify FGS timeouts, overlay bubble, and CameraX lifecycle on-device.",
            pathSupport = mapOf(
                FeaturePath.STOCK_CAMERA_INTENT to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_FEED_CAPTURE to SupportLevel.SUPPORTED,
                FeaturePath.STREAM_OUT to SupportLevel.SUPPORTED,
                FeaturePath.PHONE_CAMERA_PIP to SupportLevel.SUPPORTED,
                FeaturePath.EFFECTS_ENGINE to SupportLevel.SUPPORTED,
                FeaturePath.LIVE_CONTROLLER to SupportLevel.SUPPORTED,
                FeaturePath.SCRCPY_BRIDGE to SupportLevel.SUPPORTED,
                FeaturePath.ROOT_LSPOSED_HOOK to SupportLevel.NEEDS_SETUP
            )
        )
    )

    val referenceDevices: List<ReferenceDevice> = listOf(
        ReferenceDevice(
            name = "Moto G Play 2026",
            modelCode = "XT2615V (MediaTek Dimensity 6300)",
            androidLabel = "Android 16 (API 36)",
            modeLabel = "Stock (non-root)",
            verificationStatus = "Pending physical device pass"
        ),
        ReferenceDevice(
            name = "OnePlus 7T",
            modelCode = "HD1905 (US unlocked)",
            androidLabel = "Kali NetHunter ROM",
            modeLabel = "Rooted (Magisk / LSPosed optional)",
            verificationStatus = "Pending physical device pass"
        ),
        ReferenceDevice(
            name = "Nexus 6 / Nexus 6P",
            modelCode = "shamu / angler",
            androidLabel = "crDroid + Magisk",
            modeLabel = "Rooted (thermal-watch)",
            verificationStatus = "Pending physical device pass"
        )
    )

    fun tierForSdk(sdkInt: Int): ApiTier? = apiTiers.firstOrNull { it.matches(sdkInt) }

    fun evaluate(profile: DeviceProfile): List<FeatureEvaluation> {
        if (profile.sdkInt < MIN_SUPPORTED_SDK) {
            return FeaturePath.entries.map { path ->
                FeatureEvaluation(
                    path = path,
                    level = SupportLevel.UNSUPPORTED,
                    note = "Requires Android 8.0 (API $MIN_SUPPORTED_SDK)+; detected API ${profile.sdkInt}."
                )
            }
        }

        val tier = tierForSdk(profile.sdkInt)
        return FeaturePath.entries.map { path ->
            val baseLevel = tier?.pathSupport?.get(path) ?: SupportLevel.PARTIAL
            evaluatePath(path, baseLevel, profile)
        }
    }

    private fun evaluatePath(
        path: FeaturePath,
        baseLevel: SupportLevel,
        profile: DeviceProfile
    ): FeatureEvaluation = when (path) {
        FeaturePath.STOCK_CAMERA_INTENT -> FeatureEvaluation(
            path = path,
            level = baseLevel,
            note = "FileProvider photo/video capture + optional AAC muxing on stock Android."
        )

        FeaturePath.LIVE_FEED_CAPTURE -> if (profile.hasHardwareAvcEncoder) {
            FeatureEvaluation(
                path = path,
                level = baseLevel,
                note = "Hardware H.264 encoder available for MediaStore MP4 recording."
            )
        } else {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.PARTIAL,
                note = "Software H.264 fallback only; lower resolution/fps recommended."
            )
        }

        FeaturePath.STREAM_OUT -> when {
            !profile.hasHardwareAvcEncoder -> FeatureEvaluation(
                path = path,
                level = SupportLevel.PARTIAL,
                note = "No hardware H.264 encoder detected; stream-out may drop frames."
            )
            !profile.hasLanInterface -> FeatureEvaluation(
                path = path,
                level = SupportLevel.NEEDS_SETUP,
                note = "Connect to Wi-Fi/LAN for local MJPEG preview and OBS push."
            )
            else -> FeatureEvaluation(
                path = path,
                level = baseLevel,
                note = "Hardware H.264 + private LAN interface ready for RTMP/SRT/RTSP & MJPEG."
            )
        }

        FeaturePath.PHONE_CAMERA_PIP -> if (profile.cameraCount > 0) {
            FeatureEvaluation(
                path = path,
                level = baseLevel,
                note = "${profile.cameraCount} camera lens(es) detected for CameraX + PiP scene."
            )
        } else {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.UNSUPPORTED,
                note = "No physical camera lenses reported by CameraManager."
            )
        }

        FeaturePath.EFFECTS_ENGINE -> if (!profile.is64Bit) {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.PARTIAL,
                note = "32-bit ABI (${profile.primaryAbi}); colour/framing works, segmentation may be slower."
            )
        } else if (profile.sdkInt < 29) {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.PARTIAL,
                note = "API ${profile.sdkInt}: effects pipeline works; test LiteRT segmentation latency."
            )
        } else {
            FeatureEvaluation(
                path = path,
                level = baseLevel,
                note = "64-bit ABI (${profile.primaryAbi}) with LiteRT segmentation + LUT/framing pipeline."
            )
        }

        FeaturePath.LIVE_CONTROLLER -> if (profile.hasOverlayPermission) {
            FeatureEvaluation(
                path = path,
                level = baseLevel,
                note = "Overlay permission granted; bubble, QS tile, and notification actions ready."
            )
        } else {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.NEEDS_SETUP,
                note = "Grant 'Display over other apps' in Settings to enable the floating bubble."
            )
        }

        FeaturePath.SCRCPY_BRIDGE -> FeatureEvaluation(
            path = path,
            level = baseLevel,
            note = "Requires USB debugging (ADB) + companion desktop script (scripts/victorcam-scrcpy.sh)."
        )

        FeaturePath.ROOT_LSPOSED_HOOK -> if (profile.rootIndicatorPresent) {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.NEEDS_SETUP,
                note = "Root indicator detected. Optional path only; requires LSPosed opt-in; KYC/banking gate always enforced."
            )
        } else {
            FeatureEvaluation(
                path = path,
                level = SupportLevel.UNSUPPORTED,
                note = "Stock (non-root) device — use Stock Camera Intent, Stream-Out, or scrcpy instead."
            )
        }
    }
}
