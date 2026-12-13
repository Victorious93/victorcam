package com.victorious.cam.capture

import java.util.concurrent.atomic.AtomicReference

/** Something that can hand out a copy of its current frame. */
interface LiveFrameSource<T> {
    /** True only while running AND showing real source content (not the blank/placeholder frame). */
    val isLive: Boolean
    fun snapshot(): T?
}

/**
 * Tracks the one feed that is currently live in this process, so the camera-intent handler
 * can answer "take a photo" with the current VictorCam frame. Pure, so it is JVM-testable.
 */
class LiveFeedRegistry<T> {
    private val current = AtomicReference<LiveFrameSource<T>?>(null)

    fun register(source: LiveFrameSource<T>) {
        current.set(source)
    }

    /** Clears only if [source] is still the registered one (a newer feed may have replaced it). */
    fun unregister(source: LiveFrameSource<T>) {
        current.compareAndSet(source, null)
    }

    fun hasLiveFrame(): Boolean = current.get()?.isLive == true

    fun snapshot(): T? = current.get()?.takeIf { it.isLive }?.snapshot()
}
