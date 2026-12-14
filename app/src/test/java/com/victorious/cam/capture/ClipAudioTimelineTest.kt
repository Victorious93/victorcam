package com.victorious.cam.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipAudioTimelineTest {

    @Test
    fun durationOf_spanPlusOneFrame() {
        val pts = listOf(0L, 21_333L, 42_666L, 63_999L)
        assertEquals(63_999L + 21_333L, ClipAudioTimeline.durationOf(pts))
        assertEquals(0L, ClipAudioTimeline.durationOf(emptyList()))
        assertEquals(ClipAudioTimeline.DEFAULT_FRAME_US, ClipAudioTimeline.durationOf(listOf(500L)))
    }

    @Test
    fun durationOf_ignoresNonZeroStartOffset() {
        val pts = listOf(1_000L, 2_000L, 3_000L)
        assertEquals(2_000L + 1_000L, ClipAudioTimeline.durationOf(pts))
    }

    @Test
    fun longerAudioIsCutAtVideoEnd() {
        val t = ClipAudioTimeline(firstPtsUs = 0, audioDurationUs = 10_000_000L, limitUs = 4_000_000L)
        assertEquals(1, t.passesNeeded())
        assertEquals(3_999_999L, t.ptsFor(0, 3_999_999L))
        assertNull(t.ptsFor(0, 4_000_000L))
        assertNull(t.ptsFor(0, 9_000_000L))
    }

    @Test
    fun shorterAudioLoopsAndIsCut() {
        val t = ClipAudioTimeline(firstPtsUs = 0, audioDurationUs = 3_000_000L, limitUs = 10_000_000L)
        assertEquals(4, t.passesNeeded())
        assertEquals(500_000L, t.ptsFor(0, 500_000L))
        assertEquals(3_500_000L, t.ptsFor(1, 500_000L))
        assertEquals(9_500_000L, t.ptsFor(3, 500_000L))
        assertNull(t.ptsFor(3, 1_000_000L))
        assertNull(t.ptsFor(4, 0L))
    }

    @Test
    fun nonZeroFirstPtsIsShiftedToZero() {
        val t = ClipAudioTimeline(firstPtsUs = 2_000L, audioDurationUs = 1_000_000L, limitUs = 5_000_000L)
        assertEquals(0L, t.ptsFor(0, 2_000L))
        assertEquals(1_000_000L, t.ptsFor(1, 2_000L))
        assertEquals(0L, t.ptsFor(0, 1_000L))
    }

    @Test
    fun exactMultipleNeedsExactPasses() {
        assertEquals(2, ClipAudioTimeline(0, 5_000_000L, 10_000_000L).passesNeeded())
        assertEquals(1, ClipAudioTimeline(0, 5_000_000L, 5_000_000L).passesNeeded())
        assertEquals(1, ClipAudioTimeline(0, 5_000_000L, 1L).passesNeeded())
    }

    @Test
    fun emptyAudioOrVideoIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ClipAudioTimeline(0, 0L, 1_000L) }
        assertThrows(IllegalArgumentException::class.java) { ClipAudioTimeline(0, 1_000L, 0L) }
    }

    @Test
    fun onlyAacIsMuxable() {
        assertTrue(ClipAudioTimeline.isMuxableMime("audio/mp4a-latm"))
        assertTrue(ClipAudioTimeline.isMuxableMime("AUDIO/MP4A-LATM"))
        assertFalse(ClipAudioTimeline.isMuxableMime("audio/mpeg"))
        assertFalse(ClipAudioTimeline.isMuxableMime("audio/opus"))
        assertFalse(ClipAudioTimeline.isMuxableMime("video/avc"))
        assertFalse(ClipAudioTimeline.isMuxableMime(null))
    }
}
