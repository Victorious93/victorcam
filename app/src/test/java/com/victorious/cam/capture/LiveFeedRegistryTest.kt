package com.victorious.cam.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveFeedRegistryTest {

    private class FakeSource(var live: Boolean, var frame: String?) : LiveFrameSource<String> {
        var snapshots = 0
        override val isLive: Boolean get() = live
        override fun snapshot(): String? { snapshots++; return frame }
    }

    @Test
    fun emptyRegistryHasNoFrame() {
        val reg = LiveFeedRegistry<String>()
        assertFalse(reg.hasLiveFrame())
        assertNull(reg.snapshot())
    }

    @Test
    fun liveSourceIsSnapshotted() {
        val reg = LiveFeedRegistry<String>()
        reg.register(FakeSource(true, "frame-1"))
        assertTrue(reg.hasLiveFrame())
        assertEquals("frame-1", reg.snapshot())
    }

    @Test
    fun notLiveSourceIsNotSnapshotted() {
        val reg = LiveFeedRegistry<String>()
        val src = FakeSource(false, "blank")
        reg.register(src)
        assertFalse(reg.hasLiveFrame())
        assertNull(reg.snapshot())
        assertEquals(0, src.snapshots)
    }

    @Test
    fun newerSourceReplacesAndStaleUnregisterIsIgnored() {
        val reg = LiveFeedRegistry<String>()
        val first = FakeSource(true, "a")
        val second = FakeSource(true, "b")
        reg.register(first)
        reg.register(second)
        reg.unregister(first) // stale pipeline stopping must not clear the new one
        assertEquals("b", reg.snapshot())
        reg.unregister(second)
        assertNull(reg.snapshot())
    }
}
