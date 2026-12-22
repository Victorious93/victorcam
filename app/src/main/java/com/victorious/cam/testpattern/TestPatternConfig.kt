package com.victorious.cam.testpattern

/** The four synthetic QA patterns. */
enum class TestPatternKind(val label: String) {
    SMPTE_BARS("SMPTE colour bars"),
    MOVING_GRID("Moving grid & bounce"),
    ORIENTATION("Orientation & mirror"),
    AV_SYNC("A/V sync clap")
}

/** Output frame size of the test pattern (16:9). */
enum class TestPatternResolution(val width: Int, val height: Int, val label: String) {
    P480(854, 480, "480p"),
    P720(1280, 720, "720p"),
    P1080(1920, 1080, "1080p");

    val aspectLabel: String get() = "16:9"
}

/** Target frame rate of the test pattern. */
enum class TestPatternFps(val fps: Int) {
    FPS_15(15),
    FPS_24(24),
    FPS_30(30),
    FPS_60(60)
}

/** Which heads-up overlay lines are burned into each frame. */
data class HudOptions(
    val frameCounter: Boolean = true,
    val timestamp: Boolean = true,
    val measuredFps: Boolean = true,
    val resolutionInfo: Boolean = true
) {
    val anyEnabled: Boolean get() = frameCounter || timestamp || measuredFps || resolutionInfo
}

/** Full configuration of the QA / test-pattern feed. Immutable and JVM-testable. */
data class TestPatternConfig(
    val kind: TestPatternKind = TestPatternKind.SMPTE_BARS,
    val resolution: TestPatternResolution = TestPatternResolution.P720,
    val fps: TestPatternFps = TestPatternFps.FPS_30,
    val hud: HudOptions = HudOptions(),
    val customLabel: String = "",
    val syncIntervalSeconds: Int = 1,
    val syncBeepEnabled: Boolean = false
) {
    /** Returns a copy with out-of-range values normalised. */
    fun sanitized(): TestPatternConfig = copy(
        customLabel = sanitizeLabel(customLabel),
        syncIntervalSeconds = if (syncIntervalSeconds >= 2) 2 else 1
    )

    val width: Int get() = resolution.width
    val height: Int get() = resolution.height

    companion object {
        const val MAX_LABEL_LENGTH = 32

        /** Keeps printable characters only, trims, and caps the length. */
        fun sanitizeLabel(raw: String): String =
            raw.filter { it.code in 0x20..0x7E }.trim().take(MAX_LABEL_LENGTH)
    }
}

/** Plain key=value text codec for [TestPatternConfig]; corrupt values fall back to defaults. */
object TestPatternConfigCodec {
    const val PREFS_NAME = "victorcam_test_pattern"

    fun encode(config: TestPatternConfig): String {
        val c = config.sanitized()
        return listOf(
            "kind=${c.kind.name}",
            "resolution=${c.resolution.name}",
            "fps=${c.fps.name}",
            "hudFrame=${c.hud.frameCounter}",
            "hudTimestamp=${c.hud.timestamp}",
            "hudFps=${c.hud.measuredFps}",
            "hudResolution=${c.hud.resolutionInfo}",
            "label=${c.customLabel}",
            "syncInterval=${c.syncIntervalSeconds}",
            "beep=${c.syncBeepEnabled}"
        ).joinToString("\n")
    }

    fun decode(text: String?): TestPatternConfig {
        val d = TestPatternConfig()
        if (text.isNullOrBlank()) return d
        val map = HashMap<String, String>()
        text.lineSequence().forEach { line ->
            val i = line.indexOf('=')
            if (i > 0) map[line.substring(0, i).trim()] = line.substring(i + 1)
        }
        fun bool(key: String, fallback: Boolean): Boolean =
            map[key]?.trim()?.toBooleanStrictOrNull() ?: fallback
        return TestPatternConfig(
            kind = map["kind"]?.let { n -> TestPatternKind.entries.firstOrNull { it.name == n.trim() } } ?: d.kind,
            resolution = map["resolution"]?.let { n ->
                TestPatternResolution.entries.firstOrNull { it.name == n.trim() }
            } ?: d.resolution,
            fps = map["fps"]?.let { n -> TestPatternFps.entries.firstOrNull { it.name == n.trim() } } ?: d.fps,
            hud = HudOptions(
                frameCounter = bool("hudFrame", d.hud.frameCounter),
                timestamp = bool("hudTimestamp", d.hud.timestamp),
                measuredFps = bool("hudFps", d.hud.measuredFps),
                resolutionInfo = bool("hudResolution", d.hud.resolutionInfo)
            ),
            customLabel = map["label"] ?: d.customLabel,
            syncIntervalSeconds = map["syncInterval"]?.trim()?.toIntOrNull() ?: d.syncIntervalSeconds,
            syncBeepEnabled = bool("beep", d.syncBeepEnabled)
        ).sanitized()
    }
}
