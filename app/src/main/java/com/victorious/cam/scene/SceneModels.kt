package com.victorious.cam.scene

import java.util.Locale

/** Supported overlay layer types in [SceneDefinition]. */
enum class OverlayLayerKind {
    TEXT_BANNER,
    CLOCK_WATERMARK,
    IMAGE_BADGE
}

/** Quick corner anchors for [OverlayLayerKind.CLOCK_WATERMARK] (or custom free placement). */
enum class CornerAnchor {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    CUSTOM
}

/** Built-in one-tap stand-by / hold card templates. */
enum class StandbyTemplate {
    /** Stand-by disabled — pass live feed through with active overlay layers. */
    LIVE,
    BRB,
    STARTING_SOON,
    PRIVACY_HOLD,
    CUSTOM
}

/**
 * One ordered overlay layer composited on top of live feed frames.
 * Coordinates [x] and [y] are normalized to [0f..1f] of the frame width/height.
 */
data class OverlayLayer(
    val id: String,
    val kind: OverlayLayerKind,
    val label: String,
    val x: Float = 0.05f,
    val y: Float = 0.80f,
    val scale: Float = 1.0f,
    val opacity: Float = 0.92f,
    val visible: Boolean = true,
    val zOrder: Int = 0,
    // TEXT_BANNER fields
    val title: String = "",
    val subtitle: String = "",
    val accentColorArgb: Int = SceneColors.CYAN,
    val pillOpacity: Float = 0.78f,
    // CLOCK_WATERMARK fields
    val timePattern: String = DEFAULT_TIME_PATTERN,
    val handleText: String = "",
    val showClock: Boolean = true,
    val corner: CornerAnchor = CornerAnchor.TOP_RIGHT,
    // IMAGE_BADGE fields
    val imageUri: String? = null,
    val cornerRadiusDp: Float = 16f
) {
    fun clamped(): OverlayLayer = copy(
        id = id.ifBlank { "layer_0" },
        label = label.ifBlank { defaultLabelFor(kind) },
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f),
        scale = scale.coerceIn(MIN_SCALE, MAX_SCALE),
        opacity = opacity.coerceIn(0f, 1f),
        pillOpacity = pillOpacity.coerceIn(0f, 1f),
        timePattern = timePattern.ifBlank { DEFAULT_TIME_PATTERN },
        cornerRadiusDp = cornerRadiusDp.coerceIn(0f, MAX_CORNER_RADIUS_DP)
    )

    /** Returns normalized anchor coordinates, respecting [corner] for clock/watermark layers. */
    fun resolvedAnchor(): Pair<Float, Float> {
        if (kind == OverlayLayerKind.CLOCK_WATERMARK && corner != CornerAnchor.CUSTOM) {
            return when (corner) {
                CornerAnchor.TOP_LEFT -> 0.04f to 0.05f
                CornerAnchor.TOP_RIGHT -> 0.96f to 0.05f
                CornerAnchor.BOTTOM_LEFT -> 0.04f to 0.93f
                CornerAnchor.BOTTOM_RIGHT -> 0.96f to 0.93f
                CornerAnchor.CUSTOM -> x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
            }
        }
        return x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
    }

    companion object {
        const val MIN_SCALE = 0.25f
        const val MAX_SCALE = 3.0f
        const val MAX_CORNER_RADIUS_DP = 64f
        const val DEFAULT_TIME_PATTERN = "HH:mm:ss"

        fun defaultLabelFor(kind: OverlayLayerKind): String = when (kind) {
            OverlayLayerKind.TEXT_BANNER -> "Lower Third"
            OverlayLayerKind.CLOCK_WATERMARK -> "Clock & Handle"
            OverlayLayerKind.IMAGE_BADGE -> "Logo Badge"
        }

        fun textBanner(
            id: String,
            title: String = "VictorCam Live",
            subtitle: String = "Streaming Demo",
            x: Float = 0.05f,
            y: Float = 0.80f,
            accentColorArgb: Int = SceneColors.CYAN,
            zOrder: Int = 0
        ): OverlayLayer = OverlayLayer(
            id = id,
            kind = OverlayLayerKind.TEXT_BANNER,
            label = "Lower Third",
            x = x,
            y = y,
            title = title,
            subtitle = subtitle,
            accentColorArgb = accentColorArgb,
            zOrder = zOrder
        ).clamped()

        fun clockWatermark(
            id: String,
            handleText: String = "@victorcam",
            timePattern: String = DEFAULT_TIME_PATTERN,
            showClock: Boolean = true,
            corner: CornerAnchor = CornerAnchor.TOP_RIGHT,
            zOrder: Int = 1
        ): OverlayLayer = OverlayLayer(
            id = id,
            kind = OverlayLayerKind.CLOCK_WATERMARK,
            label = "Clock & Handle",
            x = 0.96f,
            y = 0.05f,
            timePattern = timePattern,
            handleText = handleText,
            showClock = showClock,
            corner = corner,
            zOrder = zOrder
        ).clamped()

        fun imageBadge(
            id: String,
            imageUri: String? = null,
            x: Float = 0.04f,
            y: Float = 0.05f,
            scale: Float = 1.0f,
            opacity: Float = 0.92f,
            zOrder: Int = 2
        ): OverlayLayer = OverlayLayer(
            id = id,
            kind = OverlayLayerKind.IMAGE_BADGE,
            label = "Logo Badge",
            x = x,
            y = y,
            scale = scale,
            opacity = opacity,
            imageUri = imageUri,
            zOrder = zOrder
        ).clamped()
    }
}

/** Stand-by / hold card configuration that replaces the outgoing live feed when active. */
data class StandbyScene(
    val template: StandbyTemplate = StandbyTemplate.LIVE,
    val headline: String = "",
    val subtitle: String = "",
    val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    val countdownStartedAtMs: Long = 0L,
    val primaryColorArgb: Int = SceneColors.BG_DARK,
    val accentColorArgb: Int = SceneColors.CYAN,
    val secondaryAccentArgb: Int = SceneColors.MAGENTA,
    val showLogoRing: Boolean = true,
    val customLogoUri: String? = null
) {
    val isStandbyActive: Boolean
        get() = template != StandbyTemplate.LIVE

    fun clamped(): StandbyScene = copy(
        countdownSeconds = countdownSeconds.coerceIn(0, MAX_COUNTDOWN_SECONDS),
        countdownStartedAtMs = countdownStartedAtMs.coerceAtLeast(0L)
    )

    fun resolvedHeadline(): String = headline.ifBlank { defaultHeadlineFor(template) }

    fun resolvedSubtitle(): String = subtitle.ifBlank { defaultSubtitleFor(template) }

    /**
     * Remaining countdown seconds at [nowMs], or 0 when elapsed.
     * Returns [countdownSeconds] when no countdown start timestamp is set.
     */
    fun remainingCountdownSeconds(nowMs: Long): Int {
        if (countdownSeconds <= 0) return 0
        if (countdownStartedAtMs <= 0L) return countdownSeconds
        val elapsedSec = ((nowMs - countdownStartedAtMs).coerceAtLeast(0L) / 1000L).toInt()
        return (countdownSeconds - elapsedSec).coerceAtLeast(0)
    }

    /**
     * Formatted MM:SS (or H:MM:SS) countdown string when applicable for the active template,
     * or null when no countdown should be displayed.
     */
    fun formatCountdown(nowMs: Long): String? {
        val supportsCountdown =
            template == StandbyTemplate.STARTING_SOON || template == StandbyTemplate.CUSTOM
        if (!supportsCountdown || countdownSeconds <= 0) return null
        return formatDurationSeconds(remainingCountdownSeconds(nowMs))
    }

    companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 300
        const val MAX_COUNTDOWN_SECONDS = 7200

        fun defaultHeadlineFor(template: StandbyTemplate): String = when (template) {
            StandbyTemplate.LIVE -> ""
            StandbyTemplate.BRB -> "BE RIGHT BACK"
            StandbyTemplate.STARTING_SOON -> "STREAM STARTING SOON"
            StandbyTemplate.PRIVACY_HOLD -> "PRIVACY HOLD"
            StandbyTemplate.CUSTOM -> "STAND-BY"
        }

        fun defaultSubtitleFor(template: StandbyTemplate): String = when (template) {
            StandbyTemplate.LIVE -> ""
            StandbyTemplate.BRB -> "Taking a short break — live feed paused"
            StandbyTemplate.STARTING_SOON -> "Getting everything ready — stay tuned"
            StandbyTemplate.PRIVACY_HOLD -> "Camera paused — live feed replaced"
            StandbyTemplate.CUSTOM -> "Live feed temporarily on hold"
        }

        fun formatDurationSeconds(totalSeconds: Int): String {
            val s = totalSeconds.coerceAtLeast(0)
            val hours = s / 3600
            val mins = (s % 3600) / 60
            val secs = s % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }
    }
}

/** Complete scene composer state: multi-layer overlays plus stand-by card override. */
data class SceneDefinition(
    val name: String = "Default Scene",
    val enabled: Boolean = true,
    val layers: List<OverlayLayer> = emptyList(),
    val standby: StandbyScene = StandbyScene()
) {
    /** Layers sorted from back (lowest zOrder) to front (highest zOrder). */
    fun orderedLayers(): List<OverlayLayer> =
        layers.sortedWith(compareBy<OverlayLayer> { it.zOrder }.thenBy { it.id })

    /** Visible layers sorted back-to-front for rendering. */
    fun visibleOrderedLayers(): List<OverlayLayer> =
        orderedLayers().filter { it.visible && it.opacity > 0f }

    /** True when the compositor will modify or replace outgoing frames. */
    fun hasActiveOutput(): Boolean =
        standby.isStandbyActive || (enabled && layers.any { it.visible && it.opacity > 0f })

    fun clamped(): SceneDefinition = copy(
        name = name.ifBlank { "Default Scene" },
        layers = layers.map { it.clamped() },
        standby = standby.clamped()
    )

    fun addLayer(layer: OverlayLayer): SceneDefinition {
        val nextZ = (layers.maxOfOrNull { it.zOrder } ?: -1) + 1
        val normalized = layer.copy(zOrder = nextZ).clamped()
        return copy(layers = layers.filterNot { it.id == normalized.id } + normalized)
    }

    fun updateLayer(id: String, transform: (OverlayLayer) -> OverlayLayer): SceneDefinition =
        copy(layers = layers.map { if (it.id == id) transform(it).clamped() else it })

    fun removeLayer(id: String): SceneDefinition =
        copy(layers = layers.filterNot { it.id == id })

    fun toggleLayerVisibility(id: String): SceneDefinition =
        updateLayer(id) { it.copy(visible = !it.visible) }

    /** Moves [id] one step toward the front (higher zOrder). */
    fun moveLayerUp(id: String): SceneDefinition = reorderLayer(id, +1)

    /** Moves [id] one step toward the back (lower zOrder). */
    fun moveLayerDown(id: String): SceneDefinition = reorderLayer(id, -1)

    private fun reorderLayer(id: String, delta: Int): SceneDefinition {
        val sorted = orderedLayers().toMutableList()
        val idx = sorted.indexOfFirst { it.id == id }
        if (idx < 0) return this
        val target = idx + delta
        if (target !in sorted.indices) return this
        val item = sorted.removeAt(idx)
        sorted.add(target, item)
        val reindexed = sorted.mapIndexed { i, layer -> layer.copy(zOrder = i) }
        return copy(layers = reindexed)
    }

    /** Activates a stand-by template (or returns to [StandbyTemplate.LIVE]). */
    fun withStandby(
        template: StandbyTemplate,
        nowMs: Long = System.currentTimeMillis()
    ): SceneDefinition {
        val startMs = if (template == StandbyTemplate.STARTING_SOON && standby.countdownSeconds > 0) {
            nowMs
        } else if (template == StandbyTemplate.LIVE) {
            0L
        } else {
            standby.countdownStartedAtMs
        }
        return copy(
            standby = standby.copy(
                template = template,
                countdownStartedAtMs = startMs
            ).clamped()
        )
    }

    companion object {
        fun default(): SceneDefinition = SceneDefinition(
            name = "Default Scene",
            enabled = true,
            layers = emptyList(),
            standby = StandbyScene()
        )
    }
}

/** Fleet brand ARGB constants for scene composer rendering and defaults. */
object SceneColors {
    const val BG_DARK: Int = 0xFF0B0F1A.toInt()
    const val CARD_DARK: Int = 0xFF12182B.toInt()
    const val CYAN: Int = 0xFF00E5FF.toInt()
    const val MAGENTA: Int = 0xFFFF2BD6.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val AMBER: Int = 0xFFFFB703.toInt()
    const val MUTED: Int = 0xFF94A3B8.toInt()
}
