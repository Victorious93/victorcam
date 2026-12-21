package com.victorious.cam.testpattern

import kotlin.math.abs
import kotlin.math.min

/**
 * Deterministic, zero-dependency test-pattern renderer. Draws straight into an ARGB_8888
 * [IntArray], so the same config, frame index and timestamp always produce identical pixels
 * on every device and in plain JVM unit tests.
 */
class TestPatternRenderer {

    /** Renders one frame into [out], which must hold at least width * height pixels. */
    fun render(config: TestPatternConfig, info: TestPatternFrameInfo, out: IntArray) {
        val c = config.sanitized()
        val w = c.width
        val h = c.height
        require(out.size >= w * h) { "output buffer too small" }
        val cv = PixelCanvas(out, w, h)
        when (c.kind) {
            TestPatternKind.SMPTE_BARS -> drawSmpte(cv)
            TestPatternKind.MOVING_GRID -> drawMovingGrid(cv, c, info)
            TestPatternKind.ORIENTATION -> drawOrientation(cv)
            TestPatternKind.AV_SYNC -> drawAvSync(cv, c, info)
        }
        drawHud(cv, c, info)
    }

    /** Allocates a fresh buffer and renders into it. */
    fun renderNew(config: TestPatternConfig, info: TestPatternFrameInfo): IntArray {
        val out = IntArray(config.width * config.height)
        render(config, info, out)
        return out
    }

    // ---------------------------------------------------------------- SMPTE

    private fun drawSmpte(cv: PixelCanvas) {
        val w = cv.width
        val h = cv.height
        val topEnd = h * 2 / 3
        val midEnd = topEnd + h / 12
        val barW = w / 7

        // Top: 75% gray, yellow, cyan, green, magenta, red, blue.
        val top = intArrayOf(GRAY_75, YELLOW_75, CYAN_75, GREEN_75, MAGENTA_75, RED_75, BLUE_75)
        for (i in 0 until 7) {
            val x0 = i * barW
            val x1 = if (i == 6) w else (i + 1) * barW
            cv.fillRect(x0, 0, x1, topEnd, top[i])
        }

        // Middle castellations: blue, black, magenta, black, cyan, black, gray.
        val mid = intArrayOf(BLUE_75, BLACK, MAGENTA_75, BLACK, CYAN_75, BLACK, GRAY_75)
        for (i in 0 until 7) {
            val x0 = i * barW
            val x1 = if (i == 6) w else (i + 1) * barW
            cv.fillRect(x0, topEnd, x1, midEnd, mid[i])
        }

        // Bottom: -I, 100% white, +Q, black, then PLUGE (-4%, black, +4%) and trailing black.
        val u = w / 28.0
        fun ux(n: Double): Int = Math.round(n * u).toInt().coerceIn(0, w)
        cv.fillRect(0, midEnd, ux(5.0), h, I_SIGNAL)
        cv.fillRect(ux(5.0), midEnd, ux(10.0), h, WHITE)
        cv.fillRect(ux(10.0), midEnd, ux(15.0), h, Q_SIGNAL)
        cv.fillRect(ux(15.0), midEnd, ux(20.0), h, BLACK)
        cv.fillRect(ux(20.0), midEnd, ux(21.333), h, PLUGE_BELOW)
        cv.fillRect(ux(21.333), midEnd, ux(22.667), h, BLACK)
        cv.fillRect(ux(22.667), midEnd, ux(24.0), h, PLUGE_ABOVE)
        cv.fillRect(ux(24.0), midEnd, w, h, BLACK)
    }

    // ------------------------------------------------------- moving grid

    private fun drawMovingGrid(cv: PixelCanvas, c: TestPatternConfig, info: TestPatternFrameInfo) {
        val w = cv.width
        val h = cv.height
        cv.fill(BACKGROUND)

        val cell = (h / 12).coerceAtLeast(8)
        val shift = ((info.frameIndex.coerceAtLeast(0L) * 2L) % cell).toInt()
        // Scrolling checkerboard.
        var row = 0
        var y = -cell + shift
        while (y < h) {
            var col = 0
            var x = -cell + shift
            while (x < w) {
                if ((row + col) % 2 == 0) cv.fillRect(x, y, x + cell, y + cell, CHECKER)
                x += cell
                col++
            }
            y += cell
            row++
        }
        // Alignment grid lines.
        var gx = 0
        while (gx < w) {
            cv.fillRect(gx, 0, gx + 1, h, GRID_LINE)
            gx += cell * 2
        }
        var gy = 0
        while (gy < h) {
            cv.fillRect(0, gy, w, gy + 1, GRID_LINE)
            gy += cell * 2
        }
        // Centre cross.
        cv.fillRect(w / 2 - 1, 0, w / 2 + 1, h, NEON_CYAN)
        cv.fillRect(0, h / 2 - 1, w, h / 2 + 1, NEON_CYAN)

        // Safe-area margins: 90% action-safe and 80% title-safe.
        cv.rectOutline((w * 0.05).toInt(), (h * 0.05).toInt(), (w * 0.95).toInt(), (h * 0.95).toInt(), 2, WHITE)
        cv.rectOutline((w * 0.10).toInt(), (h * 0.10).toInt(), (w * 0.90).toInt(), (h * 0.90).toInt(), 2, NEON_MAGENTA)

        // Aspect-ratio circle (round only if pixels are square and nothing is stretched).
        cv.circleOutline(w / 2, h / 2, (h * 0.40).toInt(), 3, WHITE)

        // Bouncing target: one full back-and-forth every 2 s horizontally, 3 s vertically.
        val box = (h / 10).coerceAtLeast(16)
        val fps = c.fps.fps
        val bx = TestPatternTiming.bouncePosition(info.frameIndex, fps * 2L, w - box)
        val by = TestPatternTiming.bouncePosition(info.frameIndex, fps * 3L, h - box)
        cv.fillRect(bx, by, bx + box, by + box, NEON_MAGENTA)
        cv.rectOutline(bx, by, bx + box, by + box, 3, NEON_CYAN)
        cv.fillRect(bx + box / 2 - 1, by, bx + box / 2 + 1, by + box, WHITE)
        cv.fillRect(bx, by + box / 2 - 1, bx + box, by + box / 2 + 1, WHITE)
    }

    // ------------------------------------------------------- orientation

    private fun drawOrientation(cv: PixelCanvas) {
        val w = cv.width
        val h = cv.height
        cv.fill(BACKGROUND)
        val cell = (h / 16).coerceAtLeast(6)
        var y = 0
        var row = 0
        while (y < h) {
            var x = 0
            var col = 0
            while (x < w) {
                if ((row + col) % 2 == 0) cv.fillRect(x, y, x + cell, y + cell, 0xFF151B2B.toInt())
                x += cell
                col++
            }
            y += cell
            row++
        }
        cv.rectOutline(0, 0, w, h, 4, NEON_CYAN)
        // Corner colour keys: TL cyan, TR magenta, BL yellow, BR white.
        val k = (h / 12).coerceAtLeast(10)
        cv.fillRect(0, 0, k, k, NEON_CYAN)
        cv.fillRect(w - k, 0, w, k, NEON_MAGENTA)
        cv.fillRect(0, h - k, k, h, YELLOW_75)
        cv.fillRect(w - k, h - k, w, h, WHITE)

        val s = (h / 180).coerceAtLeast(1)
        val arrow = (h / 9).coerceAtLeast(18)
        val cx = w / 2
        val cy = h / 2
        // TOP arrow points up, BOTTOM points down, LEFT points left, RIGHT points right.
        cv.arrow(cx, (h * 0.06).toInt(), arrow, Direction.UP, NEON_CYAN)
        cv.labelCentered("TOP", cx, (h * 0.06).toInt() + arrow + 4 * s, s * 2, WHITE)
        cv.arrow(cx, h - (h * 0.06).toInt(), arrow, Direction.DOWN, NEON_MAGENTA)
        cv.labelCentered("BOTTOM", cx, h - (h * 0.06).toInt() - arrow - 4 * s - BitmapFont.textHeight(s * 2), s * 2, WHITE)
        cv.arrow((w * 0.05).toInt(), cy, arrow, Direction.LEFT, NEON_CYAN)
        cv.labelCentered("LEFT", (w * 0.05).toInt() + arrow / 2, cy + arrow / 2 + 4 * s, s * 2, WHITE)
        cv.arrow(w - (w * 0.05).toInt(), cy, arrow, Direction.RIGHT, NEON_MAGENTA)
        cv.labelCentered("RIGHT", w - (w * 0.05).toInt() - arrow / 2, cy + arrow / 2 + 4 * s, s * 2, WHITE)

        // Asymmetric word: mirrored output reads backwards, rotated output is upside down.
        val big = (h / 60).coerceAtLeast(2)
        cv.labelCentered("VICTORCAM", cx, cy - BitmapFont.textHeight(big) - 6 * s, big, WHITE)
        // "F" is chiral: its arms point right only when not mirrored.
        cv.labelCentered("F", cx, cy + 6 * s, big, NEON_CYAN)
        // Small marker on the right half only, so left/right swaps are obvious.
        cv.fillRect(cx + (w * 0.12).toInt(), cy - 3 * s, cx + (w * 0.12).toInt() + 12 * s, cy + 3 * s, NEON_MAGENTA)
    }

    // ------------------------------------------------------- A/V sync

    private fun drawAvSync(cv: PixelCanvas, c: TestPatternConfig, info: TestPatternFrameInfo) {
        val w = cv.width
        val h = cv.height
        val fps = c.fps.fps
        val idx = info.frameIndex.coerceAtLeast(0L)
        val flash = TestPatternTiming.isFlashFrame(idx, fps, c.syncIntervalSeconds)
        cv.fill(if (flash) WHITE else BACKGROUND)

        val s = (h / 180).coerceAtLeast(1)
        val fg = if (flash) BLACK else WHITE
        val accent = if (flash) BLACK else NEON_CYAN

        cv.rectOutline(0, 0, w, h, 4, if (flash) BLACK else NEON_MAGENTA)
        cv.circleOutline(w / 2, h / 2, (h * 0.30).toInt(), 3, accent)

        // Sweep hand: one full turn per sync period, pointing straight up at the clap.
        val period = TestPatternTiming.syncPeriodFrames(fps, c.syncIntervalSeconds)
        val phase = (idx % period).toDouble() / period.toDouble()
        val angle = phase * 2.0 * Math.PI - Math.PI / 2.0
        val radius = (h * 0.28).toInt()
        cv.line(w / 2, h / 2, w / 2 + (Math.cos(angle) * radius).toInt(), h / 2 + (Math.sin(angle) * radius).toInt(), 4, if (flash) BLACK else NEON_MAGENTA)

        // Progress bar across the bottom of the circle area.
        val barX0 = (w * 0.2).toInt()
        val barX1 = (w * 0.8).toInt()
        val barY = (h * 0.86).toInt()
        cv.rectOutline(barX0, barY, barX1, barY + 8 * s, 2, accent)
        cv.fillRect(barX0, barY, barX0 + ((barX1 - barX0) * phase).toInt(), barY + 8 * s, accent)

        val syncIdx = TestPatternTiming.syncIndex(idx, fps, c.syncIntervalSeconds)
        val big = s * 4
        cv.labelCentered(if (flash) "SYNC" else "A/V SYNC", w / 2, (h * 0.40).toInt(), big, fg)
        cv.labelCentered("SYNC #" + String.format(java.util.Locale.US, "%05d", syncIdx), w / 2, (h * 0.40).toInt() + BitmapFont.textHeight(big) + 6 * s, s * 3, fg)
        cv.labelCentered(
            "T+" + TestPatternTiming.syncOffsetMs(syncIdx, c.syncIntervalSeconds) + "MS  EVERY " + c.syncIntervalSeconds + "S",
            w / 2,
            (h * 0.40).toInt() + BitmapFont.textHeight(big) + BitmapFont.textHeight(s * 3) + 12 * s,
            s * 2,
            fg
        )
    }

    // ------------------------------------------------------- HUD

    private fun drawHud(cv: PixelCanvas, c: TestPatternConfig, info: TestPatternFrameInfo) {
        val label = c.customLabel
        if (!c.hud.anyEnabled && label.isEmpty()) return
        val s = (cv.height / 240).coerceAtLeast(1)
        val lines = ArrayList<String>()
        if (c.hud.frameCounter) lines += TestPatternTiming.formatFrameCounter(info.frameIndex)
        if (c.hud.timestamp) lines += TestPatternTiming.formatTimestamp(info.wallClockMs)
        if (c.hud.measuredFps) lines += TestPatternTiming.formatFps(info.measuredFps, c.fps.fps)
        if (c.hud.resolutionInfo) lines += TestPatternTiming.formatResolution(c.resolution, c.fps.fps)
        if (label.isNotEmpty()) lines += label.uppercase()

        val pad = 4 * s
        val lineH = BitmapFont.textHeight(s) + 3 * s
        var maxW = 0
        for (l in lines) maxW = maxOf(maxW, BitmapFont.textWidth(l, s))
        val x0 = (cv.width * 0.10).toInt()
        val y0 = (cv.height * 0.70).toInt()
        val boxW = min(maxW + 2 * pad, cv.width - x0)
        val boxH = lines.size * lineH + pad
        cv.fillRect(x0, y0, x0 + boxW, y0 + boxH, HUD_BG)
        cv.rectOutline(x0, y0, x0 + boxW, y0 + boxH, s, NEON_CYAN)
        lines.forEachIndexed { i, l ->
            BitmapFont.draw(cv.pixels, cv.width, cv.height, l, x0 + pad, y0 + pad + i * lineH, s, WHITE)
        }
    }

    companion object {
        fun argb(r: Int, g: Int, b: Int): Int =
            (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

        val BLACK = argb(0, 0, 0)
        val WHITE = argb(255, 255, 255)
        val GRAY_75 = argb(191, 191, 191)
        val YELLOW_75 = argb(191, 191, 0)
        val CYAN_75 = argb(0, 191, 191)
        val GREEN_75 = argb(0, 191, 0)
        val MAGENTA_75 = argb(191, 0, 191)
        val RED_75 = argb(191, 0, 0)
        val BLUE_75 = argb(0, 0, 191)
        val I_SIGNAL = argb(0, 33, 76)
        val Q_SIGNAL = argb(50, 0, 106)
        val PLUGE_BELOW = argb(7, 7, 7)
        val PLUGE_ABOVE = argb(26, 26, 26)
        val BACKGROUND = 0xFF0B0F1A.toInt()
        val CHECKER = 0xFF1B2438.toInt()
        val GRID_LINE = 0xFF33405E.toInt()
        val NEON_CYAN = 0xFF00E5FF.toInt()
        val NEON_MAGENTA = 0xFFFF2BD6.toInt()
        val HUD_BG = 0xE0000000.toInt()
    }
}

internal enum class Direction { UP, DOWN, LEFT, RIGHT }

/** Minimal ARGB pixel canvas used by [TestPatternRenderer]. */
internal class PixelCanvas(val pixels: IntArray, val width: Int, val height: Int) {

    fun fill(color: Int) {
        java.util.Arrays.fill(pixels, 0, width * height, color)
    }

    /** Fills the half-open rectangle [x0, x1) x [y0, y1), clipped to the canvas. */
    fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        val xa = x0.coerceIn(0, width)
        val xb = x1.coerceIn(0, width)
        val ya = y0.coerceIn(0, height)
        val yb = y1.coerceIn(0, height)
        if (xb <= xa || yb <= ya) return
        for (y in ya until yb) {
            java.util.Arrays.fill(pixels, y * width + xa, y * width + xb, color)
        }
    }

    fun rectOutline(x0: Int, y0: Int, x1: Int, y1: Int, thickness: Int, color: Int) {
        val t = thickness.coerceAtLeast(1)
        fillRect(x0, y0, x1, y0 + t, color)
        fillRect(x0, y1 - t, x1, y1, color)
        fillRect(x0, y0, x0 + t, y1, color)
        fillRect(x1 - t, y0, x1, y1, color)
    }

    fun circleOutline(cx: Int, cy: Int, radius: Int, thickness: Int, color: Int) {
        if (radius <= 0) return
        val outer = radius.toDouble()
        val inner = (radius - thickness.coerceAtLeast(1)).coerceAtLeast(0).toDouble()
        val y0 = (cy - radius).coerceAtLeast(0)
        val y1 = (cy + radius).coerceAtMost(height - 1)
        val x0 = (cx - radius).coerceAtLeast(0)
        val x1 = (cx + radius).coerceAtMost(width - 1)
        for (y in y0..y1) {
            val dy = (y - cy).toDouble()
            for (x in x0..x1) {
                val dx = (x - cx).toDouble()
                val d = Math.sqrt(dx * dx + dy * dy)
                if (d <= outer && d >= inner) pixels[y * width + x] = color
            }
        }
    }

    fun line(x0: Int, y0: Int, x1: Int, y1: Int, thickness: Int, color: Int) {
        val steps = maxOf(abs(x1 - x0), abs(y1 - y0)).coerceAtLeast(1)
        val half = thickness.coerceAtLeast(1) / 2
        for (i in 0..steps) {
            val x = x0 + (x1 - x0) * i / steps
            val y = y0 + (y1 - y0) * i / steps
            fillRect(x - half, y - half, x + half + 1, y + half + 1, color)
        }
    }

    /** Draws a filled arrow whose tip is at ([tipX], [tipY]) pointing in [dir]. */
    fun arrow(tipX: Int, tipY: Int, size: Int, dir: Direction, color: Int) {
        val halfW = size / 2
        for (i in 0 until size) {
            val span = (halfW.toLong() * i / size.coerceAtLeast(1)).toInt()
            when (dir) {
                Direction.UP -> fillRect(tipX - span, tipY + i, tipX + span + 1, tipY + i + 1, color)
                Direction.DOWN -> fillRect(tipX - span, tipY - i, tipX + span + 1, tipY - i + 1, color)
                Direction.LEFT -> fillRect(tipX + i, tipY - span, tipX + i + 1, tipY + span + 1, color)
                Direction.RIGHT -> fillRect(tipX - i, tipY - span, tipX - i + 1, tipY + span + 1, color)
            }
        }
        // Shaft behind the head.
        val shaft = size / 5
        when (dir) {
            Direction.UP -> fillRect(tipX - shaft, tipY + size, tipX + shaft + 1, tipY + size + size / 2, color)
            Direction.DOWN -> fillRect(tipX - shaft, tipY - size - size / 2, tipX + shaft + 1, tipY - size, color)
            Direction.LEFT -> fillRect(tipX + size, tipY - shaft, tipX + size + size / 2, tipY + shaft + 1, color)
            Direction.RIGHT -> fillRect(tipX - size - size / 2, tipY - shaft, tipX - size, tipY + shaft + 1, color)
        }
    }

    fun labelCentered(text: String, cx: Int, top: Int, scale: Int, color: Int) {
        val x = cx - BitmapFont.textWidth(text, scale) / 2
        BitmapFont.draw(pixels, width, height, text, x, top, scale, color)
    }
}
