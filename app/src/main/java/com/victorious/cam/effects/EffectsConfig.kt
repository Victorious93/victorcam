package com.victorious.cam.effects

/** How the area behind the person is treated. Needs on-device segmentation unless NONE. */
enum class BackgroundMode { NONE, BLUR, COLOR, IMAGE }

/** Built-in colour looks. Each is a 4x5 colour matrix (see [ColorMatrixMath.preset]). */
enum class ColorPreset(val label: String) {
    NONE("None"),
    WARM("Warm"),
    COOL("Cool"),
    VIVID("Vivid"),
    FADE("Fade"),
    MONO("Mono"),
    NOIR("Noir"),
    SEPIA("Sepia"),
    NEON("Neon"),
}

/**
 * Every effects setting. Values outside their ranges are pulled back by [clamped]; all the
 * engine code works on clamped configs.
 *
 * These are streaming effects (framing, colour, background). There is deliberately no face
 * swap, face reshaping or anything aimed at liveness or identity checks.
 */
data class EffectsConfig(
    val enabled: Boolean = false,
    val background: BackgroundMode = BackgroundMode.NONE,
    /** Blur strength, [MIN_BLUR]..[MAX_BLUR]. */
    val blurRadius: Int = DEFAULT_BLUR,
    /** ARGB colour used by [BackgroundMode.COLOR] and as the fallback for a missing image. */
    val backgroundColor: Int = FLEET_BACKGROUND,
    val backgroundImageUri: String? = null,
    /** Person-confidence cut-off, 0.05..0.95. */
    val maskThreshold: Float = 0.5f,
    /** Edge feather around the cut-off, 0..0.5. */
    val edgeSoftness: Float = 0.15f,
    val preset: ColorPreset = ColorPreset.NONE,
    val presetIntensity: Float = 1f,
    /** A user-owned .cube 3D LUT. */
    val lutUri: String? = null,
    val lutIntensity: Float = 1f,
    /** -1..1, 0 = unchanged. */
    val brightness: Float = 0f,
    /** 0..2, 1 = unchanged. */
    val contrast: Float = 1f,
    /** 0..2, 1 = unchanged. */
    val saturation: Float = 1f,
    /** 1..[MAX_ZOOM]. */
    val zoom: Float = 1f,
    /** -1..1 of the available pan range; positive shows more of the right side. */
    val panX: Float = 0f,
    /** -1..1 of the available pan range; positive shows more of the bottom. */
    val panY: Float = 0f,
    /** -180..180, wrapped. */
    val rotationDegrees: Float = 0f,
    /** Scale up just enough that a rotated frame has no empty corners. */
    val fillOnRotate: Boolean = true,
    val mirrorHorizontal: Boolean = false,
    val mirrorVertical: Boolean = false,
) {
    fun clamped(): EffectsConfig = copy(
        blurRadius = blurRadius.coerceIn(MIN_BLUR, MAX_BLUR),
        backgroundImageUri = backgroundImageUri?.takeIf { it.isNotBlank() },
        maskThreshold = maskThreshold.finiteOr(0.5f).coerceIn(0.05f, 0.95f),
        edgeSoftness = edgeSoftness.finiteOr(0.15f).coerceIn(0f, 0.5f),
        presetIntensity = presetIntensity.finiteOr(1f).coerceIn(0f, 1f),
        lutUri = lutUri?.takeIf { it.isNotBlank() },
        lutIntensity = lutIntensity.finiteOr(1f).coerceIn(0f, 1f),
        brightness = brightness.finiteOr(0f).coerceIn(-1f, 1f),
        contrast = contrast.finiteOr(1f).coerceIn(0f, 2f),
        saturation = saturation.finiteOr(1f).coerceIn(0f, 2f),
        zoom = zoom.finiteOr(1f).coerceIn(1f, MAX_ZOOM),
        panX = panX.finiteOr(0f).coerceIn(-1f, 1f),
        panY = panY.finiteOr(0f).coerceIn(-1f, 1f),
        rotationDegrees = wrapDegrees(rotationDegrees.finiteOr(0f)),
    )

    val hasGeometry: Boolean
        get() = zoom > 1f + EPS || kotlin.math.abs(rotationDegrees) > EPS ||
            mirrorHorizontal || mirrorVertical

    val hasColorMatrix: Boolean
        get() = (preset != ColorPreset.NONE && presetIntensity > EPS) ||
            kotlin.math.abs(brightness) > EPS ||
            kotlin.math.abs(contrast - 1f) > EPS ||
            kotlin.math.abs(saturation - 1f) > EPS

    val hasLut: Boolean get() = lutUri != null && lutIntensity > EPS

    val needsSegmentation: Boolean get() = background != BackgroundMode.NONE

    /** True when processing would leave frames unchanged. */
    val isIdentity: Boolean
        get() = !enabled || (!hasGeometry && !hasColorMatrix && !hasLut && !needsSegmentation)

    /** Clears framing, colour and background but keeps the on/off switch. */
    fun reset(): EffectsConfig = EffectsConfig(enabled = enabled)

    companion object {
        const val MIN_BLUR = 1
        const val MAX_BLUR = 25
        const val DEFAULT_BLUR = 12
        const val MAX_ZOOM = 4f
        /** Fleet theme background #0B0F1A. */
        const val FLEET_BACKGROUND: Int = 0xFF0B0F1A.toInt()
        private const val EPS = 1e-3f

        /** Wraps any angle into (-180, 180]. */
        fun wrapDegrees(degrees: Float): Float {
            var d = degrees % 360f
            if (d > 180f) d -= 360f
            if (d <= -180f) d += 360f
            return d
        }

        private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
    }
}

/**
 * Flat string map for [EffectsConfig], used by SharedPreferences and backups. Unknown or
 * malformed values fall back to defaults instead of throwing.
 */
object EffectsConfigCodec {
    fun encode(config: EffectsConfig): Map<String, String> {
        val c = config.clamped()
        val m = linkedMapOf(
            "enabled" to c.enabled.toString(),
            "background" to c.background.name,
            "blurRadius" to c.blurRadius.toString(),
            "backgroundColor" to c.backgroundColor.toString(),
            "maskThreshold" to c.maskThreshold.toString(),
            "edgeSoftness" to c.edgeSoftness.toString(),
            "preset" to c.preset.name,
            "presetIntensity" to c.presetIntensity.toString(),
            "lutIntensity" to c.lutIntensity.toString(),
            "brightness" to c.brightness.toString(),
            "contrast" to c.contrast.toString(),
            "saturation" to c.saturation.toString(),
            "zoom" to c.zoom.toString(),
            "panX" to c.panX.toString(),
            "panY" to c.panY.toString(),
            "rotationDegrees" to c.rotationDegrees.toString(),
            "fillOnRotate" to c.fillOnRotate.toString(),
            "mirrorHorizontal" to c.mirrorHorizontal.toString(),
            "mirrorVertical" to c.mirrorVertical.toString(),
        )
        c.backgroundImageUri?.let { m["backgroundImageUri"] = it }
        c.lutUri?.let { m["lutUri"] = it }
        return m
    }

    fun decode(map: Map<String, String>): EffectsConfig {
        val d = EffectsConfig()
        fun f(key: String, def: Float) = map[key]?.toFloatOrNull() ?: def
        fun b(key: String, def: Boolean) = map[key]?.toBooleanStrictOrNull() ?: def
        return EffectsConfig(
            enabled = b("enabled", d.enabled),
            background = map["background"]?.let { v -> BackgroundMode.entries.firstOrNull { it.name == v } }
                ?: d.background,
            blurRadius = map["blurRadius"]?.toIntOrNull() ?: d.blurRadius,
            backgroundColor = map["backgroundColor"]?.toIntOrNull() ?: d.backgroundColor,
            backgroundImageUri = map["backgroundImageUri"],
            maskThreshold = f("maskThreshold", d.maskThreshold),
            edgeSoftness = f("edgeSoftness", d.edgeSoftness),
            preset = map["preset"]?.let { v -> ColorPreset.entries.firstOrNull { it.name == v } } ?: d.preset,
            presetIntensity = f("presetIntensity", d.presetIntensity),
            lutUri = map["lutUri"],
            lutIntensity = f("lutIntensity", d.lutIntensity),
            brightness = f("brightness", d.brightness),
            contrast = f("contrast", d.contrast),
            saturation = f("saturation", d.saturation),
            zoom = f("zoom", d.zoom),
            panX = f("panX", d.panX),
            panY = f("panY", d.panY),
            rotationDegrees = f("rotationDegrees", d.rotationDegrees),
            fillOnRotate = b("fillOnRotate", d.fillOnRotate),
            mirrorHorizontal = b("mirrorHorizontal", d.mirrorHorizontal),
            mirrorVertical = b("mirrorVertical", d.mirrorVertical),
        ).clamped()
    }
}
