package com.victorious.cam.controller

import android.graphics.Bitmap
import android.graphics.Color
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.feed.toDefaultId
import com.victorious.cam.overlay.OverlayConfig
import com.victorious.cam.pipeline.FramePipeline
import com.victorious.cam.screen.ScreenRegionFeedSource

/**
 * The main screen's state, handed over as accessors so [PipelineFeedHost] never owns UI state.
 * The main screen builds one of these once and registers a host with it.
 */
class FeedBindings(
    val pipeline: FramePipeline,
    val sources: List<FeedSource>,
    val getSelected: () -> FeedSource,
    val setSelected: (FeedSource) -> Unit,
    val getFields: () -> SourceFields,
    val setFields: (SourceFields) -> Unit,
    val getOverlay: () -> OverlayConfig,
    val setOverlay: (OverlayConfig) -> Unit,
    /** Pushes the typed inputs into [source] (the main screen's own applyConfig). */
    val applyConfig: (FeedSource, SourceFields) -> Unit,
    val onStatus: (status: String, error: String?) -> Unit
)

/** [ControllerHost] over the real pipeline and sources. */
class PipelineFeedHost(private val b: FeedBindings) : ControllerHost {
    /** True when the source was stopped (not paused in place) so resume has to start it again. */
    private var heldByStop = false

    private val builtIn: List<PresetSettingsProvider> = listOf(
        object : PresetSettingsProvider {
            override val namespace = "source"
            override fun capture(): Map<String, String> {
                val kind = kindOf(b.getSelected()) ?: return emptyMap()
                return SourceSettings.toMap(kind, b.getFields())
            }
            override suspend fun restore(values: Map<String, String>) {
                b.setFields(SourceSettings.fieldsFrom(values, b.getFields()))
            }
        },
        object : PresetSettingsProvider {
            override val namespace = "overlay"
            override fun capture(): Map<String, String> = OverlaySettings.toMap(b.getOverlay())
            override suspend fun restore(values: Map<String, String>) {
                b.setOverlay(OverlaySettings.fromMap(values, OverlayConfig()))
            }
        }
    )

    private fun providers() = builtIn + PresetSettingsRegistry.all()

    override fun sources(): List<SourceChoice> = b.sources.map { SourceChoice(it.id, it.displayName) }
    override fun currentSourceId(): String = b.getSelected().id
    override fun isFeedRunning(): Boolean = b.getSelected().isActive()

    override suspend fun startCurrent(): Result<Unit> = startSource(b.getSelected())

    override suspend fun stopCurrent() {
        b.getSelected().let { it.stop(); b.onStatus(it.statusLine(), null) }
        heldByStop = false
    }

    override suspend fun pauseCurrent() = holdSource()

    override suspend fun resumeCurrent(): Result<Unit> = releaseHold()

    override suspend fun blank() {
        holdSource()
        val bmp = Bitmap.createBitmap(b.pipeline.width, b.pipeline.height, Bitmap.Config.ARGB_8888)
        try {
            bmp.eraseColor(Color.BLACK)
            b.pipeline.pushBitmap(bmp)
        } finally {
            bmp.recycle()
        }
        b.onStatus("Feed blanked", null)
    }

    override suspend fun unblank(): Result<Unit> = releaseHold()

    override suspend fun selectAndStart(sourceId: String): Result<Unit> {
        val target = b.sources.firstOrNull { it.id == sourceId }
            ?: return Result.failure(IllegalStateException("Source not available: $sourceId"))
        b.getSelected().stop()
        heldByStop = false
        b.setSelected(target)
        return startSource(target)
    }

    override fun captureSettings(): Map<String, String> = PresetSettings.capture(providers())

    override suspend fun restoreAndStart(settings: Map<String, String>): Result<Unit> {
        val kind = SourceSettings.kindOf(settings)
            ?: return Result.failure(IllegalStateException("That preset has no source."))
        val target = b.sources.firstOrNull { it.id == kind.toDefaultId() }
            ?: return Result.failure(IllegalStateException("The source for that preset is not available."))
        b.getSelected().stop()
        heldByStop = false
        b.setSelected(target)
        PresetSettings.restore(providers(), settings)
        return startSource(target)
    }

    private suspend fun holdSource() {
        val s = b.getSelected()
        if (s is PausableFeedSource) {
            s.pause()
            heldByStop = false
        } else {
            s.stop()
            heldByStop = true
        }
        b.onStatus("Paused: ${s.displayName}", null)
    }

    private suspend fun releaseHold(): Result<Unit> {
        val s = b.getSelected()
        if (!heldByStop && s is PausableFeedSource) {
            s.resume()
            b.onStatus(s.statusLine(), null)
            return Result.success(Unit)
        }
        heldByStop = false
        return startSource(s)
    }

    private suspend fun startSource(s: FeedSource): Result<Unit> {
        if (s is ScreenRegionFeedSource) {
            // MediaProjection needs the system consent dialog, which only an activity can show.
            return Result.failure(NeedsAppException("Screen capture needs your OK inside VictorCam. Open it and press Start."))
        }
        b.applyConfig(s, b.getFields())
        return s.start()
            .onSuccess { b.onStatus(s.statusLine(), null) }
            .onFailure { e -> b.onStatus(s.statusLine(), e.message) }
    }

    companion object {
        fun kindOf(source: FeedSource): FeedSourceKind? =
            FeedSourceKind.entries.firstOrNull { it.toDefaultId() == source.id }
    }
}
