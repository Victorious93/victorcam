package com.victorious.cam.controller

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedControllerTest {
    private class FakeHost(var running: Boolean = true) : ControllerHost {
        val calls = mutableListOf<String>()
        var current = "video_file"
        var settings = mutableMapOf("source.kind" to "VIDEO_FILE", "source.uri" to "content://a.mp4")
        var failNext: Throwable? = null
        var restored: Map<String, String>? = null

        private fun maybeFail(): Result<Unit> =
            failNext?.let { failNext = null; Result.failure(it) } ?: Result.success(Unit)

        override fun sources() = listOf(SourceChoice("video_file", "Video file"), SourceChoice("image", "Still image"))
        override fun currentSourceId() = current
        override fun isFeedRunning() = running
        override suspend fun startCurrent(): Result<Unit> { calls += "start"; return maybeFail().onSuccess { running = true } }
        override suspend fun stopCurrent() { calls += "stop"; running = false }
        override suspend fun pauseCurrent() { calls += "pause" }
        override suspend fun resumeCurrent(): Result<Unit> { calls += "resume"; return maybeFail() }
        override suspend fun blank() { calls += "blank" }
        override suspend fun unblank(): Result<Unit> { calls += "unblank"; return maybeFail() }
        override suspend fun selectAndStart(sourceId: String): Result<Unit> {
            calls += "select:$sourceId"
            return maybeFail().onSuccess { current = sourceId; running = true }
        }
        override fun captureSettings(): Map<String, String> = settings.toMap()
        override suspend fun restoreAndStart(settings: Map<String, String>): Result<Unit> {
            calls += "restore"
            restored = settings
            return maybeFail().onSuccess { running = true }
        }
    }

    private fun TestScope.controller(storage: QuickPresetStorage = InMemoryQuickPresetStorage()) =
        FeedController(CoroutineScope(StandardTestDispatcher(testScheduler)), storage, clock = { 1234L })

    @Test
    fun startsOfflineAndAsksToOpenTheApp() = runTest {
        val c = controller()
        assertEquals(FeedMode.OFFLINE, c.state.value.mode)
        assertEquals(FeedController.Outcome.NEEDS_APP, c.execute(ControlIntent.Toggle))
        assertNotNull(c.state.value.message)
    }

    @Test
    fun attachMirrorsHostAndDetachGoesOffline() = runTest {
        val c = controller()
        val h = FakeHost(running = true)
        c.attach(h)
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertEquals("Video file", c.state.value.sourceName)
        c.detach(h)
        assertEquals(FeedMode.OFFLINE, c.state.value.mode)
        assertTrue(c.state.value.sources.isEmpty())
    }

    @Test
    fun staleDetachDoesNotKnockOutANewerHost() = runTest {
        val c = controller()
        val old = FakeHost(); val new = FakeHost()
        c.attach(old); c.attach(new)
        c.detach(old)
        assertEquals(FeedMode.LIVE, c.state.value.mode)
    }

    @Test
    fun toggleWalksLivePausedLiveAndCallsTheHost() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        c.execute(ControlIntent.Toggle)
        assertEquals(FeedMode.PAUSED, c.state.value.mode)
        assertTrue(c.isFrozen())
        c.execute(ControlIntent.Toggle)
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertFalse(c.isFrozen())
        assertEquals(listOf("pause", "resume"), h.calls)
    }

    @Test
    fun blankThenUnblank() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        c.execute(ControlIntent.Blank)
        assertEquals(FeedMode.BLANK, c.state.value.mode)
        assertTrue(c.isFrozen())
        c.execute(ControlIntent.Unblank)
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertEquals(listOf("blank", "unblank"), h.calls)
    }

    @Test
    fun idleToggleStartsTheFeed() = runTest {
        val c = controller(); val h = FakeHost(running = false); c.attach(h)
        assertEquals(FeedMode.IDLE, c.state.value.mode)
        c.execute(ControlIntent.Toggle)
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertEquals(listOf("start"), h.calls)
    }

    @Test
    fun failedStartFallsBackToIdleWithMessage() = runTest {
        val c = controller(); val h = FakeHost(running = false); c.attach(h)
        h.failNext = IllegalStateException("No video URI selected")
        assertEquals(FeedController.Outcome.FAILED, c.execute(ControlIntent.Toggle))
        assertEquals(FeedMode.IDLE, c.state.value.mode)
        assertEquals("No video URI selected", c.state.value.message)
    }

    @Test
    fun needsAppFailureIsReportedSoSurfacesCanOpenTheApp() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        h.failNext = NeedsAppException("Screen capture needs your OK inside VictorCam.")
        assertEquals(FeedController.Outcome.NEEDS_APP, c.execute(ControlIntent.SelectSource("screen_region")))
        assertEquals(FeedMode.IDLE, c.state.value.mode)
    }

    @Test
    fun selectSourceSwitchesAndGoesLive() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        c.execute(ControlIntent.Pause)
        c.execute(ControlIntent.SelectSource("image"))
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertEquals("image", c.state.value.sourceId)
        assertNull(c.state.value.activeSlot)
    }

    @Test
    fun saveSlotStoresHostSettingsAndPersists() = runTest {
        val store = InMemoryQuickPresetStorage()
        val c = controller(store); val h = FakeHost(); c.attach(h)
        assertTrue(c.saveSlot(1))
        val saved = store.book[1]!!
        assertEquals("Preset 2", saved.name)
        assertEquals(h.settings, saved.settings)
        assertEquals(1234L, saved.updatedAt)
        assertEquals(1, c.state.value.activeSlot)
        assertEquals(saved, c.state.value.presets[1])
    }

    @Test
    fun savingAgainKeepsTheNameAndRenameWorks() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        c.saveSlot(0, "Stage demo")
        h.settings["source.uri"] = "content://b.mp4"
        c.saveSlot(0)
        assertEquals("Stage demo", c.state.value.presets[0]!!.name)
        assertEquals("content://b.mp4", c.state.value.presets[0]!!.settings["source.uri"])
        c.renameSlot(0, "  Renamed ")
        assertEquals("Renamed", c.state.value.presets[0]!!.name)
        c.renameSlot(0, "   ")
        assertEquals("Renamed", c.state.value.presets[0]!!.name)
    }

    @Test
    fun applySlotRestoresTheSavedSettingsAndGoesLive() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        c.saveSlot(2)
        c.execute(ControlIntent.Pause)
        assertEquals(FeedController.Outcome.DONE, c.execute(ControlIntent.ApplySlot(2)))
        assertEquals(FeedMode.LIVE, c.state.value.mode)
        assertEquals(2, c.state.value.activeSlot)
        assertEquals(h.settings, h.restored)
    }

    @Test
    fun applyingAnEmptySlotFailsWithAHint() = runTest {
        val c = controller(); val h = FakeHost(); c.attach(h)
        assertEquals(FeedController.Outcome.FAILED, c.execute(ControlIntent.ApplySlot(4)))
        assertTrue(c.state.value.message!!.contains("empty"))
        assertFalse(h.calls.contains("restore"))
    }

    @Test
    fun saveWithoutAHostDoesNothing() = runTest {
        val store = InMemoryQuickPresetStorage()
        val c = controller(store)
        assertFalse(c.saveSlot(0))
        assertNull(store.book[0])
        assertFalse(c.saveSlot(9))
    }

    @Test
    fun clearSlotRemovesItAndPersists() = runTest {
        val store = InMemoryQuickPresetStorage()
        val c = controller(store); val h = FakeHost(); c.attach(h)
        c.saveSlot(3)
        c.clearSlot(3)
        assertNull(store.book[3])
        assertNull(c.state.value.presets[3])
        assertNull(c.state.value.activeSlot)
    }

    @Test
    fun presetsLoadedFromStorageAtConstruction() = runTest {
        val b = QuickPresetBook().with(QuickPreset(0, "Saved earlier", mapOf("source.kind" to "IMAGE")))
        val c = controller(InMemoryQuickPresetStorage(b))
        assertEquals("Saved earlier", c.state.value.presets[0]!!.name)
    }

    @Test
    fun dispatchRunsOnTheScopeAndReportsNeedsApp() = runTest {
        val c = controller()
        var opened = 0
        c.dispatch(ControlIntent.Toggle) { opened++ }
        advanceUntilIdle()
        assertEquals(1, opened)
    }
}
