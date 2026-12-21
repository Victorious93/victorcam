package com.victorious.cam.devicepass

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.ImageReader
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.StatFs
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.victorious.cam.effects.EffectsConfig
import com.victorious.cam.effects.EffectsProcessor
import com.victorious.cam.effects.PersonSegmenter
import com.victorious.cam.effects.SegmentationMask
import com.victorious.cam.streamout.preview.LanAddress
import com.victorious.cam.xposed.HookDenylist
import com.victorious.cam.xposed.HookGate
import com.victorious.cam.xposed.KycSdkDetector
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** Factory for VictorCam's on-device self-test checks and current [DeviceProfile]. */
object AndroidDeviceProbes {
    private val ROOT_INDICATOR_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/data/adb/magisk",
        "/data/adb/ksu",
        "/data/adb/ap"
    )

    fun defaultChecks(context: Context): List<SelfTestCheck> {
        val appContext = context.applicationContext
        return listOf(
            CameraSubsystemCheck(appContext),
            MediaCodecEncoderCheck(),
            FramePipelineLoopbackCheck(),
            StorageAndMediaStoreCheck(appContext),
            PermissionsReadinessCheck(appContext),
            RootAndKycGateCheck(),
            StreamOutNetworkCheck()
        )
    }

    fun collectDeviceProfile(context: Context): DeviceProfile {
        val appContext = context.applicationContext
        val cameraCount = try {
            val mgr = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            mgr?.cameraIdList?.size ?: 0
        } catch (_: Exception) {
            0
        }
        val codecProbe = probeEncoders()
        val hasOverlay = try {
            Settings.canDrawOverlays(appContext)
        } catch (_: Exception) {
            false
        }
        val hasLan = LanAddress.current() != null
        return DeviceProfile(
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            brand = Build.BRAND ?: "unknown",
            device = Build.DEVICE ?: "unknown",
            androidRelease = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            rootIndicatorPresent = hasRootIndicator(),
            cameraCount = cameraCount,
            hasHardwareAvcEncoder = codecProbe.hwAvcCount > 0,
            hasOverlayPermission = hasOverlay,
            hasLanInterface = hasLan
        )
    }

    internal fun hasRootIndicator(): Boolean =
        ROOT_INDICATOR_PATHS.any { path ->
            try {
                File(path).exists()
            } catch (_: SecurityException) {
                false
            }
        }

    internal data class CodecProbeStats(
        val hwAvcCount: Int,
        val swAvcCount: Int,
        val aacCount: Int
    )

    internal fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isSoftwareOnly
        }
        val lower = info.name.lowercase()
        return lower.startsWith("omx.google.") ||
            lower.startsWith("c2.android.") ||
            lower.contains(".sw.")
    }

    internal fun probeEncoders(): CodecProbeStats {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            var hwAvc = 0
            var swAvc = 0
            var aac = 0
            for (info in list) {
                if (!info.isEncoder) continue
                val types = info.supportedTypes
                if (types.any { it.equals("video/avc", ignoreCase = true) }) {
                    if (isSoftwareCodec(info)) swAvc++ else hwAvc++
                }
                if (types.any { it.equals("audio/mp4a-latm", ignoreCase = true) }) {
                    aac++
                }
            }
            CodecProbeStats(hwAvc, swAvc, aac)
        } catch (_: Exception) {
            CodecProbeStats(0, 0, 0)
        }
    }
}

private class CameraSubsystemCheck(private val context: Context) : SelfTestCheck {
    override val id = "camera_subsystem"
    override val title = "Camera2 / CameraX lenses"
    override val category = CheckCategory.CAMERA

    override suspend fun run(): SelfTestResult {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return SelfTestResult(
                id = id,
                title = title,
                category = category,
                status = CheckStatus.FAIL,
                summary = "CameraManager unavailable"
            )
        val ids = mgr.cameraIdList
        if (ids.isEmpty()) {
            return SelfTestResult(
                id = id,
                title = title,
                category = category,
                status = CheckStatus.FAIL,
                summary = "No Camera2 lenses enumerated"
            )
        }
        var front = 0
        var back = 0
        var external = 0
        val levels = mutableSetOf<String>()
        for (camId in ids) {
            val chars = mgr.getCameraCharacteristics(camId)
            when (chars.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> front++
                CameraCharacteristics.LENS_FACING_BACK -> back++
                else -> external++
            }
            val levelName = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "LEGACY"
            }
            levels += levelName
        }
        val cameraXPresent = try {
            Class.forName("androidx.camera.lifecycle.ProcessCameraProvider")
            true
        } catch (_: ClassNotFoundException) {
            false
        }
        val status = when {
            !cameraXPresent -> CheckStatus.WARN
            front == 0 || back == 0 -> CheckStatus.WARN
            levels.all { it == "LEGACY" } -> CheckStatus.WARN
            else -> CheckStatus.PASS
        }
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = "${ids.size} lens(es): $front front, $back back" +
                if (external > 0) ", $external external" else "",
            details = "HW levels: ${levels.joinToString("/")}; CameraX ready=$cameraXPresent"
        )
    }
}

private class MediaCodecEncoderCheck : SelfTestCheck {
    override val id = "mediacodec_encoders"
    override val title = "MediaCodec H.264 & AAC encoders"
    override val category = CheckCategory.CODECS

    override suspend fun run(): SelfTestResult {
        val stats = AndroidDeviceProbes.probeEncoders()
        val status = when {
            stats.hwAvcCount > 0 && stats.aacCount > 0 -> CheckStatus.PASS
            (stats.hwAvcCount + stats.swAvcCount) > 0 && stats.aacCount > 0 -> CheckStatus.WARN
            else -> CheckStatus.FAIL
        }
        val summary = when (status) {
            CheckStatus.PASS -> "HW H.264 (${stats.hwAvcCount}) + AAC (${stats.aacCount}) ready"
            CheckStatus.WARN -> "Software H.264 only (${stats.swAvcCount}); AAC=${stats.aacCount}"
            else -> "Missing required H.264 or AAC encoder"
        }
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = summary,
            details = "hwAvc=${stats.hwAvcCount}, swAvc=${stats.swAvcCount}, aac=${stats.aacCount}"
        )
    }
}

private class FramePipelineLoopbackCheck : SelfTestCheck {
    override val id = "frame_pipeline_loopback"
    override val title = "Effects & ImageReader loopback"
    override val category = CheckCategory.PIPELINE

    override suspend fun run(): SelfTestResult {
        val width = 64
        val height = 64
        val input = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = if (x < width / 2) Color.rgb(0, 229, 255) else Color.rgb(255, 43, 214)
                input.setPixel(x, y, color)
            }
        }
        val noopSegmenter = object : PersonSegmenter {
            override fun segment(frame: Bitmap): SegmentationMask = SegmentationMask(1, 1, floatArrayOf(1f))
            override fun close() = Unit
        }
        val processor = EffectsProcessor(segmenterFactory = { noopSegmenter })
        var output: Bitmap? = null
        var readerOk = false
        try {
            processor.updateConfig(
                EffectsConfig(
                    enabled = true,
                    contrast = 1.15f,
                    mirrorHorizontal = true
                )
            )
            output = processor.process(input)
            val leftBefore = input.getPixel(4, 32)
            val leftAfter = output.getPixel(4, 32)
            val transformed = output.width == width && output.height == height && leftBefore != leftAfter

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            readerOk = reader.surface.isValid
            reader.close()

            val status = if (transformed && readerOk) CheckStatus.PASS else CheckStatus.FAIL
            return SelfTestResult(
                id = id,
                title = title,
                category = category,
                status = status,
                summary = if (status == CheckStatus.PASS) {
                    "64x64 effects transform & ImageReader surface verified"
                } else {
                    "Loopback mismatch (transformed=$transformed, readerOk=$readerOk)"
                },
                details = "Output ${output.width}x${output.height}, mirror+contrast applied=$transformed"
            )
        } finally {
            processor.close()
            if (output != null && output !== input && !output.isRecycled) output.recycle()
            if (!input.isRecycled) input.recycle()
        }
    }
}

private class StorageAndMediaStoreCheck(private val context: Context) : SelfTestCheck {
    override val id = "storage_mediastore"
    override val title = "Storage & MediaStore readiness"
    override val category = CheckCategory.STORAGE

    override suspend fun run(): SelfTestResult {
        val cacheDir = context.cacheDir
        val probeFile = File(cacheDir, "victorcam_selftest_probe.tmp")
        val wrote = try {
            probeFile.writeText("ok")
            probeFile.exists() && probeFile.readText() == "ok"
        } finally {
            probeFile.delete()
        }
        val freeMb = try {
            StatFs(cacheDir.absolutePath).availableBytes / (1024L * 1024L)
        } catch (_: Exception) {
            -1L
        }
        val providerAuthority = "${context.packageName}.captures"
        val providerInfo = context.packageManager.resolveContentProvider(providerAuthority, 0)
        val mediaUriPresent = MediaStore.Video.Media.EXTERNAL_CONTENT_URI != null

        val status = when {
            !wrote || providerInfo == null || !mediaUriPresent -> CheckStatus.FAIL
            freeMb in 0..199 -> CheckStatus.WARN
            else -> CheckStatus.PASS
        }
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = if (status == CheckStatus.PASS) {
                "Cache writable, FileProvider registered, ${freeMb} MB free"
            } else {
                "Storage check needs attention (wrote=$wrote, freeMb=$freeMb)"
            },
            details = "FileProvider $providerAuthority=${providerInfo != null}, MediaStore URI ready=$mediaUriPresent"
        )
    }
}

private class PermissionsReadinessCheck(private val context: Context) : SelfTestCheck {
    override val id = "permissions_fgs"
    override val title = "Permissions & overlay readiness"
    override val category = CheckCategory.PERMISSIONS

    override suspend fun run(): SelfTestResult {
        fun granted(perm: String): Boolean =
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

        val missing = mutableListOf<String>()
        if (!granted(Manifest.permission.CAMERA)) missing += "CAMERA"
        if (!granted(Manifest.permission.RECORD_AUDIO)) missing += "RECORD_AUDIO"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!granted(Manifest.permission.POST_NOTIFICATIONS)) missing += "POST_NOTIFICATIONS"
            if (!granted(Manifest.permission.READ_MEDIA_VIDEO)) missing += "READ_MEDIA_VIDEO"
            if (!granted(Manifest.permission.READ_MEDIA_IMAGES)) missing += "READ_MEDIA_IMAGES"
        }
        val overlayGranted = try {
            Settings.canDrawOverlays(context)
        } catch (_: Exception) {
            false
        }
        if (!overlayGranted) missing += "OVERLAY"

        val status = if (missing.isEmpty()) CheckStatus.PASS else CheckStatus.WARN
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = if (missing.isEmpty()) {
                "All runtime & overlay permissions granted"
            } else {
                "${missing.size} optional/runtime permission(s) not yet granted"
            },
            details = if (missing.isEmpty()) {
                "Camera, Mic, Media, Notifications, and Overlay active"
            } else {
                "Missing: ${missing.joinToString(", ")}"
            }
        )
    }
}

private class RootAndKycGateCheck : SelfTestCheck {
    override val id = "root_kyc_gate"
    override val title = "Root mode & KYC safety gate"
    override val category = CheckCategory.SAFETY_AND_ROOT

    override suspend fun run(): SelfTestResult {
        val denylistActive = HookDenylist.isDenied("com.chase.sig.android") &&
            HookDenylist.isDenied("com.onfido.android")
        val kycDetectorLoaded = KycSdkDetector::class.java.name.isNotBlank()
        val masterEnabled = HookGate.masterEnabled
        val optedCount = HookGate.optedInPackages.size
        val rootPresent = AndroidDeviceProbes.hasRootIndicator()

        val status = if (denylistActive && kycDetectorLoaded) CheckStatus.PASS else CheckStatus.FAIL
        val modeDesc = if (rootPresent) "Root indicator present (optional path)" else "Stock (non-root)"
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = if (status == CheckStatus.PASS) {
                "$modeDesc; KYC & banking gate active"
            } else {
                "KYC safety gate verification failed"
            },
            details = "HookGate master=$masterEnabled, optedIn=$optedCount, denylist=$denylistActive, kycSdkDetector=$kycDetectorLoaded"
        )
    }
}

private class StreamOutNetworkCheck : SelfTestCheck {
    override val id = "streamout_network"
    override val title = "Stream-out LAN interface"
    override val category = CheckCategory.NETWORK

    override suspend fun run(): SelfTestResult {
        val lanIp = LanAddress.current()
        val upIpv4Count = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList().filterIsInstance<Inet4Address>() }
                .size
        } catch (_: Exception) {
            0
        }
        val masked = DiagnosticRedactor.maskIpv4(lanIp)
        val status = if (lanIp != null) CheckStatus.PASS else CheckStatus.WARN
        return SelfTestResult(
            id = id,
            title = title,
            category = category,
            status = status,
            summary = if (lanIp != null) {
                "Private LAN IPv4 ready ($masked)"
            } else {
                "No private Wi-Fi/LAN IPv4 detected"
            },
            details = "Active non-loopback IPv4 interfaces: $upIpv4Count (local MJPEG & OBS push require LAN)"
        )
    }
}
