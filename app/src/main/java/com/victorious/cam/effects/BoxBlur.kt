package com.victorious.cam.effects

/**
 * Separable box blur on ARGB pixels with edge clamping. Run it on a downscaled frame and
 * repeat it for a cheap near-Gaussian background blur.
 */
object BoxBlur {
    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 1): IntArray {
        require(pixels.size >= width * height) { "pixels too small" }
        if (radius <= 0 || width <= 0 || height <= 0 || passes <= 0) return pixels
        val tmp = IntArray(width * height)
        repeat(passes) {
            pass(pixels, tmp, width, height, radius, horizontal = true)
            pass(tmp, pixels, width, height, radius, horizontal = false)
        }
        return pixels
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var sa = 0
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                sa += (p ushr 24) and 0xFF
                sr += (p shr 16) and 0xFF
                sg += (p shr 8) and 0xFF
                sb += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val out = src[idx(i - r)]
                val inn = src[idx(i + r + 1)]
                sa += ((inn ushr 24) and 0xFF) - ((out ushr 24) and 0xFF)
                sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** Box radius on a 1/[downscale] frame for a blur strength in 1..25. */
    fun radiusFor(strength: Int, downscale: Int): Int =
        maxOf(1, (strength.coerceIn(EffectsConfig.MIN_BLUR, EffectsConfig.MAX_BLUR) * 2 + downscale - 1) / downscale)
}
