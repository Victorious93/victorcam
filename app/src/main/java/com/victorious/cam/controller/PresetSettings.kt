package com.victorious.cam.controller

import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.overlay.OverlayConfig
import com.victorious.cam.overlay.OverlayPosition

/**
 * A feature that contributes settings to quick presets under its own namespace
 * (`source`, `overlay`, and later for example `effects` or `stream`). Keys are `namespace.name`.
 */
interface PresetSettingsProvider {
    val namespace: String
    fun capture(): Map<String, String>
    suspend fun restore(values: Map<String, String>)
}

/** Providers beyond the built-in source and overlay ones; other features register here at startup. */
object PresetSettingsRegistry {
    private val extra = java.util.concurrent.CopyOnWriteArrayList<PresetSettingsProvider>()

    fun register(provider: PresetSettingsProvider) {
        extra.removeAll { it.namespace == provider.namespace }
        extra.add(provider)
    }

    fun unregister(namespace: String) {
        extra.removeAll { it.namespace == namespace }
    }

    fun all(): List<PresetSettingsProvider> = extra.toList()
}

/** Pure helpers that run a set of providers over a settings map. */
object PresetSettings {
    /** Union of every provider's capture. Keys outside the provider's namespace are dropped. */
    fun capture(providers: List<PresetSettingsProvider>): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (p in providers) {
            val prefix = p.namespace + "."
            for ((k, v) in p.capture()) if (k.startsWith(prefix)) out[k] = v
        }
        return out
    }

    /** Hands each provider only the keys in its namespace. */
    suspend fun restore(providers: List<PresetSettingsProvider>, settings: Map<String, String>) {
        for (p in providers) {
            val prefix = p.namespace + "."
            val own = settings.filterKeys { it.startsWith(prefix) }
            if (own.isNotEmpty()) p.restore(own)
        }
    }
}

object SettingsKeys {
    const val SOURCE_KIND = "source.kind"
    const val SOURCE_URI = "source.uri"
    const val SOURCE_URL = "source.url"
    const val SOURCE_CROP = "source.crop"

    const val OVERLAY_TEXT_ENABLED = "overlay.text.enabled"
    const val OVERLAY_TEXT = "overlay.text"
    const val OVERLAY_TEXT_POSITION = "overlay.text.position"
    const val OVERLAY_TEXT_OPACITY = "overlay.text.opacity"
    const val OVERLAY_LOGO_ENABLED = "overlay.logo.enabled"
    const val OVERLAY_LOGO_URI = "overlay.logo.uri"
    const val OVERLAY_LOGO_POSITION = "overlay.logo.position"
    const val OVERLAY_LOGO_OPACITY = "overlay.logo.opacity"
    const val OVERLAY_TIMESTAMP_ENABLED = "overlay.timestamp.enabled"
    const val OVERLAY_TIMESTAMP_POSITION = "overlay.timestamp.position"
    const val OVERLAY_TIMESTAMP_OPACITY = "overlay.timestamp.opacity"
    const val OVERLAY_TIMESTAMP_PATTERN = "overlay.timestamp.pattern"
}

/** The main screen's source inputs that a preset restores. */
data class SourceFields(
    val mediaUri: String = "content://demo/sample.mp4",
    val networkUrl: String = "rtsp://",
    val cropCsv: String = "0,0,1280,720"
)

/** Source selection and its inputs <-> settings map. */
object SourceSettings {
    fun toMap(kind: FeedSourceKind, fields: SourceFields): Map<String, String> {
        val out = linkedMapOf(SettingsKeys.SOURCE_KIND to kind.name)
        when (kind) {
            FeedSourceKind.NETWORK_STREAM -> out[SettingsKeys.SOURCE_URL] = fields.networkUrl
            FeedSourceKind.SCREEN_REGION -> out[SettingsKeys.SOURCE_CROP] = fields.cropCsv
            FeedSourceKind.VIDEO_FILE, FeedSourceKind.IMAGE, FeedSourceKind.LOOPING_CLIP ->
                out[SettingsKeys.SOURCE_URI] = fields.mediaUri
            else -> Unit
        }
        return out
    }

    fun kindOf(settings: Map<String, String>): FeedSourceKind? =
        settings[SettingsKeys.SOURCE_KIND]?.let { n -> FeedSourceKind.entries.firstOrNull { it.name == n } }

    /** Keys that are absent keep the current value. */
    fun fieldsFrom(settings: Map<String, String>, current: SourceFields): SourceFields = current.copy(
        mediaUri = settings[SettingsKeys.SOURCE_URI] ?: current.mediaUri,
        networkUrl = settings[SettingsKeys.SOURCE_URL] ?: current.networkUrl,
        cropCsv = settings[SettingsKeys.SOURCE_CROP] ?: current.cropCsv
    )
}

/** [OverlayConfig] <-> settings map. Bad or missing values fall back to [base]. */
object OverlaySettings {
    fun toMap(c: OverlayConfig): Map<String, String> {
        val out = linkedMapOf(
            SettingsKeys.OVERLAY_TEXT_ENABLED to c.textEnabled.toString(),
            SettingsKeys.OVERLAY_TEXT to c.text,
            SettingsKeys.OVERLAY_TEXT_POSITION to c.textPosition.name,
            SettingsKeys.OVERLAY_TEXT_OPACITY to c.textOpacity.toString(),
            SettingsKeys.OVERLAY_LOGO_ENABLED to c.logoEnabled.toString(),
            SettingsKeys.OVERLAY_LOGO_POSITION to c.logoPosition.name,
            SettingsKeys.OVERLAY_LOGO_OPACITY to c.logoOpacity.toString(),
            SettingsKeys.OVERLAY_TIMESTAMP_ENABLED to c.timestampEnabled.toString(),
            SettingsKeys.OVERLAY_TIMESTAMP_POSITION to c.timestampPosition.name,
            SettingsKeys.OVERLAY_TIMESTAMP_OPACITY to c.timestampOpacity.toString(),
            SettingsKeys.OVERLAY_TIMESTAMP_PATTERN to c.timestampPattern
        )
        c.logoUri?.let { out[SettingsKeys.OVERLAY_LOGO_URI] = it }
        return out
    }

    fun fromMap(m: Map<String, String>, base: OverlayConfig = OverlayConfig()): OverlayConfig {
        fun bool(k: String, d: Boolean) = m[k]?.toBooleanStrictOrNull() ?: d
        fun opacity(k: String, d: Float) = m[k]?.toFloatOrNull()?.takeIf { it in 0f..1f } ?: d
        fun pos(k: String, d: OverlayPosition) =
            m[k]?.let { n -> OverlayPosition.entries.firstOrNull { it.name == n } } ?: d
        return OverlayConfig(
            textEnabled = bool(SettingsKeys.OVERLAY_TEXT_ENABLED, base.textEnabled),
            text = m[SettingsKeys.OVERLAY_TEXT] ?: base.text,
            textPosition = pos(SettingsKeys.OVERLAY_TEXT_POSITION, base.textPosition),
            textOpacity = opacity(SettingsKeys.OVERLAY_TEXT_OPACITY, base.textOpacity),
            logoEnabled = bool(SettingsKeys.OVERLAY_LOGO_ENABLED, base.logoEnabled),
            logoUri = if (m.containsKey(SettingsKeys.OVERLAY_LOGO_ENABLED)) m[SettingsKeys.OVERLAY_LOGO_URI] else base.logoUri,
            logoPosition = pos(SettingsKeys.OVERLAY_LOGO_POSITION, base.logoPosition),
            logoOpacity = opacity(SettingsKeys.OVERLAY_LOGO_OPACITY, base.logoOpacity),
            timestampEnabled = bool(SettingsKeys.OVERLAY_TIMESTAMP_ENABLED, base.timestampEnabled),
            timestampPosition = pos(SettingsKeys.OVERLAY_TIMESTAMP_POSITION, base.timestampPosition),
            timestampOpacity = opacity(SettingsKeys.OVERLAY_TIMESTAMP_OPACITY, base.timestampOpacity),
            timestampPattern = m[SettingsKeys.OVERLAY_TIMESTAMP_PATTERN]?.takeIf { it.isNotBlank() } ?: base.timestampPattern
        )
    }
}
