package com.victorious.cam.scene

/**
 * Pure-Kotlin codec between [SceneDefinition] and flat string maps (for SharedPreferences and
 * [com.victorious.cam.controller.PresetSettingsRegistry] under the [NAMESPACE] prefix) as well
 * as a compact JSON string representation.
 */
object SceneCodec {
    const val NAMESPACE = "scene_composer"
    private const val PREFIX = "$NAMESPACE."

    const val KEY_NAME = "${PREFIX}name"
    const val KEY_ENABLED = "${PREFIX}enabled"
    const val KEY_STANDBY_TEMPLATE = "${PREFIX}standby.template"
    const val KEY_STANDBY_HEADLINE = "${PREFIX}standby.headline"
    const val KEY_STANDBY_SUBTITLE = "${PREFIX}standby.subtitle"
    const val KEY_STANDBY_COUNTDOWN_SEC = "${PREFIX}standby.countdown_sec"
    const val KEY_STANDBY_COUNTDOWN_START = "${PREFIX}standby.countdown_start_ms"
    const val KEY_STANDBY_PRIMARY_COLOR = "${PREFIX}standby.primary_color"
    const val KEY_STANDBY_ACCENT_COLOR = "${PREFIX}standby.accent_color"
    const val KEY_STANDBY_SECONDARY_ACCENT = "${PREFIX}standby.secondary_accent"
    const val KEY_STANDBY_SHOW_LOGO = "${PREFIX}standby.show_logo"
    const val KEY_STANDBY_LOGO_URI = "${PREFIX}standby.logo_uri"
    const val KEY_LAYER_COUNT = "${PREFIX}layer.count"

    fun encodeToMap(scene: SceneDefinition): Map<String, String> {
        val c = scene.clamped()
        val out = linkedMapOf<String, String>()
        out[KEY_NAME] = c.name
        out[KEY_ENABLED] = c.enabled.toString()

        val sb = c.standby
        out[KEY_STANDBY_TEMPLATE] = sb.template.name
        out[KEY_STANDBY_HEADLINE] = sb.headline
        out[KEY_STANDBY_SUBTITLE] = sb.subtitle
        out[KEY_STANDBY_COUNTDOWN_SEC] = sb.countdownSeconds.toString()
        out[KEY_STANDBY_COUNTDOWN_START] = sb.countdownStartedAtMs.toString()
        out[KEY_STANDBY_PRIMARY_COLOR] = sb.primaryColorArgb.toString()
        out[KEY_STANDBY_ACCENT_COLOR] = sb.accentColorArgb.toString()
        out[KEY_STANDBY_SECONDARY_ACCENT] = sb.secondaryAccentArgb.toString()
        out[KEY_STANDBY_SHOW_LOGO] = sb.showLogoRing.toString()
        sb.customLogoUri?.let { out[KEY_STANDBY_LOGO_URI] = it }

        val ordered = c.orderedLayers()
        out[KEY_LAYER_COUNT] = ordered.size.toString()
        ordered.forEachIndexed { i, layer ->
            val lp = "${PREFIX}layer.$i."
            out[lp + "id"] = layer.id
            out[lp + "kind"] = layer.kind.name
            out[lp + "label"] = layer.label
            out[lp + "x"] = layer.x.toString()
            out[lp + "y"] = layer.y.toString()
            out[lp + "scale"] = layer.scale.toString()
            out[lp + "opacity"] = layer.opacity.toString()
            out[lp + "visible"] = layer.visible.toString()
            out[lp + "z"] = layer.zOrder.toString()
            out[lp + "title"] = layer.title
            out[lp + "subtitle"] = layer.subtitle
            out[lp + "accent"] = layer.accentColorArgb.toString()
            out[lp + "pill_opacity"] = layer.pillOpacity.toString()
            out[lp + "time_pattern"] = layer.timePattern
            out[lp + "handle"] = layer.handleText
            out[lp + "show_clock"] = layer.showClock.toString()
            out[lp + "corner"] = layer.corner.name
            layer.imageUri?.let { out[lp + "image_uri"] = it }
            out[lp + "corner_radius"] = layer.cornerRadiusDp.toString()
        }
        return out
    }

    fun decodeFromMap(
        map: Map<String, String>,
        fallback: SceneDefinition = SceneDefinition.default()
    ): SceneDefinition {
        if (map.isEmpty()) return fallback.clamped()

        fun str(k: String, d: String) = map[k] ?: d
        fun bool(k: String, d: Boolean) = map[k]?.toBooleanStrictOrNull() ?: d
        fun intVal(k: String, d: Int) = map[k]?.toIntOrNull() ?: d
        fun longVal(k: String, d: Long) = map[k]?.toLongOrNull() ?: d
        fun floatVal(k: String, d: Float) = map[k]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: d

        val template = map[KEY_STANDBY_TEMPLATE]?.let { name ->
            StandbyTemplate.entries.firstOrNull { it.name == name }
        } ?: fallback.standby.template

        val standby = StandbyScene(
            template = template,
            headline = str(KEY_STANDBY_HEADLINE, fallback.standby.headline),
            subtitle = str(KEY_STANDBY_SUBTITLE, fallback.standby.subtitle),
            countdownSeconds = intVal(KEY_STANDBY_COUNTDOWN_SEC, fallback.standby.countdownSeconds),
            countdownStartedAtMs = longVal(KEY_STANDBY_COUNTDOWN_START, fallback.standby.countdownStartedAtMs),
            primaryColorArgb = intVal(KEY_STANDBY_PRIMARY_COLOR, fallback.standby.primaryColorArgb),
            accentColorArgb = intVal(KEY_STANDBY_ACCENT_COLOR, fallback.standby.accentColorArgb),
            secondaryAccentArgb = intVal(KEY_STANDBY_SECONDARY_ACCENT, fallback.standby.secondaryAccentArgb),
            showLogoRing = bool(KEY_STANDBY_SHOW_LOGO, fallback.standby.showLogoRing),
            customLogoUri = if (map.containsKey(KEY_STANDBY_TEMPLATE)) map[KEY_STANDBY_LOGO_URI] else fallback.standby.customLogoUri
        )

        val layers = if (map.containsKey(KEY_LAYER_COUNT)) {
            val count = intVal(KEY_LAYER_COUNT, 0).coerceIn(0, MAX_LAYERS)
            buildList {
                for (i in 0 until count) {
                    val lp = "${PREFIX}layer.$i."
                    val kind = map[lp + "kind"]?.let { name ->
                        OverlayLayerKind.entries.firstOrNull { it.name == name }
                    } ?: continue
                    val corner = map[lp + "corner"]?.let { name ->
                        CornerAnchor.entries.firstOrNull { it.name == name }
                    } ?: CornerAnchor.TOP_RIGHT
                    add(
                        OverlayLayer(
                            id = str(lp + "id", "layer_$i"),
                            kind = kind,
                            label = str(lp + "label", OverlayLayer.defaultLabelFor(kind)),
                            x = floatVal(lp + "x", 0.05f),
                            y = floatVal(lp + "y", 0.80f),
                            scale = floatVal(lp + "scale", 1.0f),
                            opacity = floatVal(lp + "opacity", 0.92f),
                            visible = bool(lp + "visible", true),
                            zOrder = intVal(lp + "z", i),
                            title = str(lp + "title", ""),
                            subtitle = str(lp + "subtitle", ""),
                            accentColorArgb = intVal(lp + "accent", SceneColors.CYAN),
                            pillOpacity = floatVal(lp + "pill_opacity", 0.78f),
                            timePattern = str(lp + "time_pattern", OverlayLayer.DEFAULT_TIME_PATTERN),
                            handleText = str(lp + "handle", ""),
                            showClock = bool(lp + "show_clock", true),
                            corner = corner,
                            imageUri = map[lp + "image_uri"],
                            cornerRadiusDp = floatVal(lp + "corner_radius", 16f)
                        )
                    )
                }
            }
        } else {
            fallback.layers
        }

        return SceneDefinition(
            name = str(KEY_NAME, fallback.name),
            enabled = bool(KEY_ENABLED, fallback.enabled),
            layers = layers,
            standby = standby
        ).clamped()
    }

    /** Encodes [scene] as a flat JSON object of its [encodeToMap] key/value pairs. */
    fun toJson(scene: SceneDefinition): String {
        val entries = encodeToMap(scene).entries.joinToString(",") { (k, v) ->
            "\"" + escapeJson(k) + "\":\"" + escapeJson(v) + "\""
        }
        return "{$entries}"
    }

    /** Decodes a flat JSON string produced by [toJson] back into a [SceneDefinition]. */
    fun fromJson(json: String, fallback: SceneDefinition = SceneDefinition.default()): SceneDefinition {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return fallback.clamped()
        val parsed = linkedMapOf<String, String>()
        var i = 1
        val end = trimmed.length - 1
        while (i < end) {
            while (i < end && (trimmed[i].isWhitespace() || trimmed[i] == ',')) i++
            if (i >= end) break
            val (key, nextAfterKey) = readJsonString(trimmed, i) ?: return fallback.clamped()
            i = nextAfterKey
            while (i < end && trimmed[i].isWhitespace()) i++
            if (i >= end || trimmed[i] != ':') return fallback.clamped()
            i++
            while (i < end && trimmed[i].isWhitespace()) i++
            val (value, nextAfterVal) = readJsonString(trimmed, i) ?: return fallback.clamped()
            i = nextAfterVal
            parsed[key] = value
        }
        return decodeFromMap(parsed, fallback)
    }

    private fun escapeJson(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun readJsonString(s: String, start: Int): Pair<String, Int>? {
        if (start >= s.length || s[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"') return sb.toString() to (i + 1)
            if (ch == '\\' && i + 1 < s.length) {
                i++
                when (s[i]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    else -> sb.append(s[i])
                }
            } else {
                sb.append(ch)
            }
            i++
        }
        return null
    }

    private const val MAX_LAYERS = 32
}
