package com.victorious.cam.testpattern

import com.victorious.cam.controller.PausableFeedSource
import com.victorious.cam.feed.FeedSource
import com.victorious.cam.pipeline.FramePipeline
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPatternFeedSourceTest {

    @Test
    fun identity_andPausable() {
        val s: FeedSource = TestPatternFeedSource()
        assertEquals("test_pattern", s.id)
        assertTrue(s is PausableFeedSource)
        assertFalse(s.isActive())
        assertTrue(s.statusLine().startsWith("Idle"))
    }

    @Test
    fun start_requiresBoundPipeline() = runTest {
        val s = TestPatternFeedSource()
        assertTrue(s.start().isFailure)
    }

    @Test
    fun startPauseResumeStop_jvmPath() = runTest {
        val s = TestPatternFeedSource(fixedConfig = TestPatternConfig(kind = TestPatternKind.MOVING_GRID))
        s.bindPipeline(FramePipeline(16, 16))
        assertTrue(s.start().isSuccess)
        assertTrue(s.isActive())
        assertEquals(TestPatternKind.MOVING_GRID, s.currentConfig().kind)
        s.pause()
        assertTrue(s.isPaused())
        assertEquals("QA test pattern paused", s.statusLine())
        s.resume()
        assertFalse(s.isPaused())
        s.stop()
        assertFalse(s.isActive())
    }

    @Test
    fun beep_isSplitIntoMixerBlocks() {
        val pcm = SyncBeepMath.beepPcm()
        val frames = SyncBeepMath.SAMPLE_RATE * SyncBeepMath.BEEP_MS / 1000
        assertEquals(frames * 2, pcm.size)
        assertTrue(pcm.any { it.toInt() != 0 })
        // Fade starts near silence.
        assertTrue(kotlin.math.abs(pcm[0].toInt()) < 500)
        val blocks = SyncBeepMath.splitIntoBlocks(pcm)
        assertEquals(4, blocks.size)
        val blockSamples = (SyncBeepMath.SAMPLE_RATE * SyncBeepMath.BLOCK_MS / 1000) * 2
        assertTrue(blocks.all { it.size == blockSamples })
        assertTrue(SyncBeepMath.splitIntoBlocks(ShortArray(0)).isEmpty())
    }
}
