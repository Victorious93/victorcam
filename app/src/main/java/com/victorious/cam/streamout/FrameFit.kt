package com.victorious.cam.streamout

/** Integer rectangle (left, top, right, bottom). */
data class FitRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Letterbox / pillarbox math for drawing a feed frame into the encoder surface. Pure. */
object FrameFit {
    /** Largest rect with the source aspect ratio that fits centred in the destination. */
    fun fit(srcW: Int, srcH: Int, dstW: Int, dstH: Int): FitRect {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return FitRect(0, 0, dstW.coerceAtLeast(0), dstH.coerceAtLeast(0))
        // Compare srcW/srcH with dstW/dstH without floating point.
        return if (srcW.toLong() * dstH >= srcH.toLong() * dstW) {
            val h = (srcH.toLong() * dstW / srcW).toInt()
            val top = (dstH - h) / 2
            FitRect(0, top, dstW, top + h)
        } else {
            val w = (srcW.toLong() * dstH / srcH).toInt()
            val left = (dstW - w) / 2
            FitRect(left, 0, left + w, dstH)
        }
    }

    /** Size for preview JPEGs: keeps aspect, long edge at most [maxEdge], never upscales, even numbers. */
    fun scaledDown(srcW: Int, srcH: Int, maxEdge: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 0 to 0
        val long = maxOf(srcW, srcH)
        if (long <= maxEdge) return srcW to srcH
        val w = (srcW.toLong() * maxEdge / long).toInt().coerceAtLeast(2)
        val h = (srcH.toLong() * maxEdge / long).toInt().coerceAtLeast(2)
        return (w - w % 2) to (h - h % 2)
    }
}
