package com.victorious.cam.controller

/**
 * Optional capability: freeze and continue a source without tearing it down.
 * Sources that do not implement it are stopped on pause and started again on resume.
 */
interface PausableFeedSource {
    fun pause()
    fun resume()
}
