package com.victorious.cam.scene

import android.content.Context
import com.victorious.cam.controller.PresetSettingsProvider
import com.victorious.cam.controller.PresetSettingsRegistry
import com.victorious.cam.effects.EffectsMedia
import com.victorious.cam.effects.FrameProcessor
import com.victorious.cam.effects.FrameProcessorChain
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.flow.StateFlow
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * App-wide owner of the Scene Composer & Stand-by Scenes state:
 * - Persists [SceneDefinition] in SharedPreferences.
 * - Registers a [PresetSettingsProvider] under [SceneCodec.NAMESPACE] so Live Controller quick
 *   presets save and restore scenes and stand-by state.
 * - Chains [processor] onto any attached [FramePipeline] without clobbering existing stages
 *   such as [com.victorious.cam.effects.EffectsProcessor].
 */
class SceneComposerController private constructor(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val pipelines = CopyOnWriteArrayList<WeakReference<FramePipeline>>()

    val processor = SceneCompositor(
        loadImage = { uri -> EffectsMedia.decodeImage(appContext, uri) }
    )

    val scene: StateFlow<SceneDefinition> get() = processor.scene

    init {
        processor.update(load())
    }

    /** Registers this controller with [PresetSettingsRegistry] for quick-preset save/restore. */
    fun registerPresetProvider() {
        PresetSettingsRegistry.register(presetProvider())
    }

    fun presetProvider(): PresetSettingsProvider = object : PresetSettingsProvider {
        override val namespace: String = SceneCodec.NAMESPACE
        override fun capture(): Map<String, String> = SceneCodec.encodeToMap(scene.value)
        override suspend fun restore(values: Map<String, String>) {
            val decoded = SceneCodec.decodeFromMap(values, scene.value)
            updateScene(decoded)
        }
    }

    /**
     * Attaches [processor] to [pipeline], preserving any already-attached [FrameProcessor]
     * (such as [com.victorious.cam.effects.EffectsProcessor]) via [FrameProcessorChain].
     */
    fun attach(pipeline: FramePipeline) {
        val current = pipeline.frameProcessor
        if (current !== processor && current !is SceneAwareChain) {
            pipeline.frameProcessor = if (current == null) {
                processor
            } else {
                SceneAwareChain(current, processor)
            }
        }
        pipelines.removeAll { it.get() == null || it.get() === pipeline }
        pipelines.add(WeakReference(pipeline))
        if (scene.value.standby.isStandbyActive) {
            refreshPipeline(pipeline, scene.value)
        }
    }

    fun updateScene(definition: SceneDefinition) {
        val clamped = definition.clamped()
        processor.update(clamped)
        persist(clamped)
        notifyPipelines(clamped)
    }

    fun setOverlaysEnabled(enabled: Boolean) {
        updateScene(scene.value.copy(enabled = enabled))
    }

    fun addTextBanner(
        title: String = "VictorCam Live",
        subtitle: String = "Streaming Demo"
    ): String {
        val id = newLayerId("banner")
        updateScene(scene.value.addLayer(OverlayLayer.textBanner(id = id, title = title, subtitle = subtitle)))
        return id
    }

    fun addClockWatermark(
        handleText: String = "@victorcam",
        corner: CornerAnchor = CornerAnchor.TOP_RIGHT
    ): String {
        val id = newLayerId("clock")
        updateScene(scene.value.addLayer(OverlayLayer.clockWatermark(id = id, handleText = handleText, corner = corner)))
        return id
    }

    fun addImageBadge(imageUri: String? = null): String {
        val id = newLayerId("badge")
        updateScene(scene.value.addLayer(OverlayLayer.imageBadge(id = id, imageUri = imageUri)))
        return id
    }

    fun updateLayer(id: String, transform: (OverlayLayer) -> OverlayLayer) {
        updateScene(scene.value.updateLayer(id, transform))
    }

    fun removeLayer(id: String) {
        updateScene(scene.value.removeLayer(id))
    }

    fun toggleLayerVisibility(id: String) {
        updateScene(scene.value.toggleLayerVisibility(id))
    }

    fun moveLayerUp(id: String) {
        updateScene(scene.value.moveLayerUp(id))
    }

    fun moveLayerDown(id: String) {
        updateScene(scene.value.moveLayerDown(id))
    }

    fun activateStandby(template: StandbyTemplate) {
        updateScene(scene.value.withStandby(template))
    }

    fun updateStandby(transform: (StandbyScene) -> StandbyScene) {
        updateScene(scene.value.copy(standby = transform(scene.value.standby).clamped()))
    }

    fun resetDefaults() {
        processor.clearImageCache()
        updateScene(SceneDefinition.default())
    }

    private fun notifyPipelines(def: SceneDefinition) {
        val dead = mutableListOf<WeakReference<FramePipeline>>()
        for (ref in pipelines) {
            val p = ref.get()
            if (p == null) {
                dead.add(ref)
            } else {
                refreshPipeline(p, def)
            }
        }
        if (dead.isNotEmpty()) pipelines.removeAll(dead)
    }

    private fun refreshPipeline(pipeline: FramePipeline, def: SceneDefinition) {
        if (!pipeline.reprocess() && def.standby.isStandbyActive) {
            try {
                val card = processor.renderStandbyCard(pipeline.width, pipeline.height, def.standby)
                pipeline.pushComposited(card)
                if (!card.isRecycled) card.recycle()
            } catch (_: Throwable) {
                // Safe fallback in headless/unit-test environments
            }
        }
    }

    private fun persist(def: SceneDefinition) {
        val editor = prefs.edit().clear()
        SceneCodec.encodeToMap(def).forEach { (k, v) -> editor.putString(k, v) }
        editor.apply()
    }

    private fun load(): SceneDefinition {
        val raw = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        return SceneCodec.decodeFromMap(raw, SceneDefinition.default())
    }

    private fun newLayerId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().take(8)}"

    /** Marker wrapper so [attach] never double-wraps [SceneCompositor]. */
    private class SceneAwareChain(
        upstream: FrameProcessor,
        sceneProcessor: SceneCompositor
    ) : FrameProcessor {
        private val chain = FrameProcessorChain(listOf(upstream, sceneProcessor))
        override fun process(input: android.graphics.Bitmap): android.graphics.Bitmap =
            chain.process(input)
    }

    companion object {
        const val PREFS_NAME = "victorcam_scene_composer"

        @Volatile
        private var instance: SceneComposerController? = null

        fun get(context: Context): SceneComposerController =
            instance ?: synchronized(this) {
                instance ?: SceneComposerController(context.applicationContext).also { instance = it }
            }
    }
}
