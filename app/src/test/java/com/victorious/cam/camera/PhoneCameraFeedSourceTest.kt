package com.victorious.cam.camera

import com.victorious.cam.feed.FeedSourceFactory
import com.victorious.cam.feed.FeedSourceKind
import com.victorious.cam.scene.DecodedVideoFeedSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCameraFeedSourceTest {
    @Test
    fun factoryCreatesPhoneCamera() {
        val s = FeedSourceFactory.create(FeedSourceKind.PHONE_CAMERA)
        assertTrue(s is PhoneCameraFeedSource)
        assertEquals("phone_camera", s.id)
    }

    @Test
    fun jvmPathStartsAndStopsWithoutContext() = runTest {
        val s = PhoneCameraFeedSource()
        assertTrue(s.start().isSuccess)
        assertTrue(s.isActive())
        s.stop()
        assertFalse(s.isActive())
    }

    @Test
    fun applySettingsWhileStoppedJustStores() = runTest {
        val s = PhoneCameraFeedSource()
        s.applySettings(CameraSettings(lens = CameraLens.FRONT, fps = 500))
        assertEquals(CameraLens.FRONT, s.settings.lens)
        assertEquals(CameraSettings.MAX_FPS, s.settings.fps)
    }

    @Test
    fun decodedVideoNeedsUri() = runTest {
        assertTrue(DecodedVideoFeedSource().start().isFailure)
    }
}
