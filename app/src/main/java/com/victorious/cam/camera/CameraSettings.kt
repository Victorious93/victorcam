package com.victorious.cam.camera

/** Which physical camera to open. Pure (no Android types) so it is JVM-testable. */
enum class CameraLens(val label: String) {
    BACK("Back"),
    FRONT("Front")
}

/**
 * Requested capture size. CameraX picks the closest size the device supports
 * (closest lower, then higher), so the real size can differ; see
 * [PhoneCameraFeedSource.actualSize].
 */
enum class CameraResolution(val label: String, val width: Int, val height: Int) {
    SD_480("480p", 640, 480),
    HD_720("720p", 1280, 720),
    FHD_1080("1080p", 1920, 1080)
}

/** Settings for the in-process phone camera source. */
data class CameraSettings(
    val lens: CameraLens = CameraLens.BACK,
    val resolution: CameraResolution = CameraResolution.HD_720,
    /** Target frames per second; the device's closest supported AE range is used. */
    val fps: Int = 30,
    val torch: Boolean = false,
    /** Mirror the front camera like a selfie preview. Ignored for the back camera. */
    val mirrorFront: Boolean = true
) {
    /** True when switching between [old] and this needs the camera to be re-bound. */
    fun needsRebindFrom(old: CameraSettings): Boolean =
        lens != old.lens || resolution != old.resolution || fps != old.fps

    val mirrored: Boolean get() = lens == CameraLens.FRONT && mirrorFront

    companion object {
        val FPS_CHOICES = listOf(15, 24, 30, 60)
        const val MIN_FPS = 1
        const val MAX_FPS = 60
    }
}
