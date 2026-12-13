package com.victorious.cam.capture

import android.graphics.Bitmap

/** Process-wide registry of the live [com.victorious.cam.pipeline.FramePipeline]. */
object LiveFeed {
    val registry = LiveFeedRegistry<Bitmap>()
}
