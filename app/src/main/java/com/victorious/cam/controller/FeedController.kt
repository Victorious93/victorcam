package com.victorious.cam.controller

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What every controller surface (bubble, tile, notification, in-app card) renders. */
data class ControllerState(
    val mode: FeedMode = FeedMode.OFFLINE,
    val sourceId: String? = null,
    val sources: List<SourceChoice> = emptyList(),
    val presets: List<QuickPreset?> = List(QuickPresetBook.SLOT_COUNT) { null },
    val activeSlot: Int? = null,
    /** Last problem or hint, shown by the surfaces. Cleared by the next successful action. */
    val message: String? = null
) {
    val sourceName: String? get() = sources.firstOrNull { it.id == sourceId }?.name
}

/**
 * Single place that runs controller commands against the registered [ControllerHost].
 * Commands are serialised; failures fall back to [FeedMode.IDLE] with a message.
 */
class FeedController(
    private val scope: CoroutineScope,
    private val storage: QuickPresetStorage,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private var host: ControllerHost? = null
    private var book: QuickPresetBook = storage.load()
    private val _state = MutableStateFlow(ControllerState(presets = book.slots))
    val state: StateFlow<ControllerState> = _state

    /** True while the feed should not be re-composited (paused or blanked). */
    fun isFrozen(): Boolean = _state.value.mode.let { it == FeedMode.PAUSED || it == FeedMode.BLANK }

    fun attach(newHost: ControllerHost) {
        host = newHost
        _state.update {
            it.copy(
                mode = if (newHost.isFeedRunning()) FeedMode.LIVE else FeedMode.IDLE,
                sourceId = newHost.currentSourceId(),
                sources = newHost.sources(),
                message = null
            )
        }
    }

    /** Ignored when a newer host has already replaced [oldHost]. */
    fun detach(oldHost: ControllerHost) {
        if (host !== oldHost) return
        host = null
        _state.update { it.copy(mode = FeedMode.OFFLINE, sourceId = null, sources = emptyList(), activeSlot = null) }
    }

    /** Runs [intent] on the scope. [onNeedsApp] fires when VictorCam's screen has to be opened first. */
    fun dispatch(intent: ControlIntent, onNeedsApp: () -> Unit = {}): Job = scope.launch {
        if (execute(intent) == Outcome.NEEDS_APP) onNeedsApp()
    }

    fun dispatchSaveSlot(slot: Int): Job = scope.launch { saveSlot(slot) }

    enum class Outcome { DONE, FAILED, NEEDS_APP }

    suspend fun execute(intent: ControlIntent): Outcome = mutex.withLock {
        val h = host
        val now = _state.value.mode
        val t = FeedModeMachine.reduce(now, intent)
        if (h == null || t.action == HostAction.OPEN_APP) {
            _state.update { it.copy(message = "Open VictorCam first, then use the controller.") }
            return Outcome.NEEDS_APP
        }
        if (t.action == HostAction.NONE) return Outcome.DONE
        val result: Result<Unit> = runCatching {
            when (t.action) {
                HostAction.START -> h.startCurrent()
                HostAction.STOP -> { h.stopCurrent(); Result.success(Unit) }
                HostAction.PAUSE -> { h.pauseCurrent(); Result.success(Unit) }
                HostAction.RESUME -> h.resumeCurrent()
                HostAction.BLANK -> { h.blank(); Result.success(Unit) }
                HostAction.UNBLANK -> h.unblank()
                HostAction.SELECT_SOURCE -> h.selectAndStart((intent as ControlIntent.SelectSource).sourceId)
                HostAction.APPLY_SLOT -> applySlotLocked(h, (intent as ControlIntent.ApplySlot).slot)
                HostAction.NONE, HostAction.OPEN_APP -> Result.success(Unit)
            }
        }.getOrElse { Result.failure(it) }
        return finish(h, t, intent, result)
    }

    private fun finish(h: ControllerHost, t: Transition, intent: ControlIntent, result: Result<Unit>): Outcome {
        val err = result.exceptionOrNull()
        if (err == null) {
            _state.update {
                it.copy(
                    mode = t.mode,
                    sourceId = h.currentSourceId(),
                    sources = h.sources(),
                    activeSlot = when (intent) {
                        is ControlIntent.ApplySlot -> intent.slot
                        is ControlIntent.SelectSource -> null
                        else -> it.activeSlot
                    },
                    message = null
                )
            }
            return Outcome.DONE
        }
        val needsApp = err is NeedsAppException
        _state.update {
            it.copy(
                mode = if (t.action == HostAction.PAUSE || t.action == HostAction.BLANK) it.mode else FeedMode.IDLE,
                sourceId = h.currentSourceId(),
                sources = h.sources(),
                message = err.message ?: "That did not work."
            )
        }
        return if (needsApp) Outcome.NEEDS_APP else Outcome.FAILED
    }

    private suspend fun applySlotLocked(h: ControllerHost, slot: Int): Result<Unit> {
        val preset = book.slots.getOrNull(slot)
            ?: return Result.failure(IllegalStateException("Preset ${slot + 1} is empty. Long-press it to save the current setup."))
        return h.restoreAndStart(preset.settings)
    }

    /** Saves the host's current source and settings into [slot], keeping its name if it has one. */
    suspend fun saveSlot(slot: Int, name: String? = null): Boolean = mutex.withLock {
        val h = host
        if (h == null || slot !in 0 until QuickPresetBook.SLOT_COUNT) {
            _state.update { it.copy(message = "Open VictorCam first, then save a preset.") }
            return false
        }
        val existing = book.slots[slot]
        val label = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.name
            ?: QuickPresetBook.defaultName(slot)
        book = book.with(QuickPreset(slot, label, h.captureSettings(), clock()))
        storage.save(book)
        _state.update { it.copy(presets = book.slots, activeSlot = slot, message = "Saved to $label.") }
        true
    }

    suspend fun clearSlot(slot: Int) = mutex.withLock {
        if (slot !in 0 until QuickPresetBook.SLOT_COUNT) return@withLock
        book = book.cleared(slot)
        storage.save(book)
        _state.update {
            it.copy(presets = book.slots, activeSlot = it.activeSlot.takeIf { a -> a != slot }, message = null)
        }
    }

    suspend fun renameSlot(slot: Int, name: String) = mutex.withLock {
        val p = book.slots.getOrNull(slot) ?: return@withLock
        val label = name.trim()
        if (label.isEmpty()) return@withLock
        book = book.with(p.copy(name = label, updatedAt = clock()))
        storage.save(book)
        _state.update { it.copy(presets = book.slots) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}

/** Process-wide controller shared by the main screen, overlay service, tile and notification. */
object LiveController {
    @Volatile private var instance: FeedController? = null

    fun install(context: Context): FeedController =
        instance ?: synchronized(this) {
            instance ?: FeedController(
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                QuickPresetPrefs(context.applicationContext)
            ).also { instance = it }
        }

    /** True when a feed is paused or blanked; safe to call before [install]. */
    fun isFrozen(): Boolean = instance?.isFrozen() ?: false

    /** The installed controller; throws if [install] has not run (every entry point calls it first). */
    fun get(): FeedController = checkNotNull(instance) { "LiveController.install(context) not called" }
}
