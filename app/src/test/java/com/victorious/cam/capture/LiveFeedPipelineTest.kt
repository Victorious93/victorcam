package com.victorious.cam.capture

import android.graphics.Bitmap
import android.graphics.Color
import com.victorious.cam.pipeline.FramePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LiveFeedPipelineTest {

    @Test
    fun pipelineIsLiveOnlyWithRealContentWhileRunning() {
        val pipe = FramePipeline(64, 48)
        pipe.start()
        Thread.sleep(100)
        // Blank start frame and placeholders are not "live" content.
        assertFalse(LiveFeed.registry.hasLiveFrame())
        pipe.pushPlaceholder("no media")
        assertFalse(LiveFeed.registry.hasLiveFrame())

        val src = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.MAGENTA)
        pipe.pushBitmap(src)
        assertTrue(LiveFeed.registry.hasLiveFrame())
        val snap = LiveFeed.registry.snapshot()
        assertNotNull(snap)
        assertEquals(64, snap!!.width)

        pipe.stop()
        assertFalse(LiveFeed.registry.hasLiveFrame())
    }
}
