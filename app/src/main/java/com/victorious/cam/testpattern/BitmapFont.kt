package com.victorious.cam.testpattern

/**
 * Tiny built-in 5x7 bitmap font, so the test pattern text is identical on every device and in
 * plain JVM unit tests (no android.graphics.Paint dependency).
 */
object BitmapFont {
    const val GLYPH_WIDTH = 5
    const val GLYPH_HEIGHT = 7

    private val glyphs: Map<Char, Array<String>> = mapOf(
        ' ' to arrayOf(".....", ".....", ".....", ".....", ".....", ".....", "....."),
        '0' to arrayOf(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
        '1' to arrayOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
        '2' to arrayOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
        '3' to arrayOf("#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###."),
        '4' to arrayOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
        '5' to arrayOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
        '6' to arrayOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
        '7' to arrayOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
        '8' to arrayOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
        '9' to arrayOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
        'A' to arrayOf(".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
        'B' to arrayOf("####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."),
        'C' to arrayOf(".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."),
        'D' to arrayOf("####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."),
        'E' to arrayOf("#####", "#....", "#....", "####.", "#....", "#....", "#####"),
        'F' to arrayOf("#####", "#....", "#....", "####.", "#....", "#....", "#...."),
        'G' to arrayOf(".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####"),
        'H' to arrayOf("#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"),
        'I' to arrayOf(".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###."),
        'J' to arrayOf("..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##.."),
        'K' to arrayOf("#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"),
        'L' to arrayOf("#....", "#....", "#....", "#....", "#....", "#....", "#####"),
        'M' to arrayOf("#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"),
        'N' to arrayOf("#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#"),
        'O' to arrayOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        'P' to arrayOf("####.", "#...#", "#...#", "####.", "#....", "#....", "#...."),
        'Q' to arrayOf(".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"),
        'R' to arrayOf("####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"),
        'S' to arrayOf(".####", "#....", "#....", ".###.", "....#", "....#", "####."),
        'T' to arrayOf("#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."),
        'U' to arrayOf("#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        'V' to arrayOf("#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."),
        'W' to arrayOf("#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#."),
        'X' to arrayOf("#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#"),
        'Y' to arrayOf("#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."),
        'Z' to arrayOf("#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"),
        ':' to arrayOf(".....", "..#..", "..#..", ".....", "..#..", "..#..", "....."),
        '.' to arrayOf(".....", ".....", ".....", ".....", ".....", ".##..", ".##.."),
        '-' to arrayOf(".....", ".....", ".....", "#####", ".....", ".....", "....."),
        '/' to arrayOf("....#", "....#", "...#.", "..#..", ".#...", "#....", "#...."),
        '(' to arrayOf("...#.", "..#..", ".#...", ".#...", ".#...", "..#..", "...#."),
        ')' to arrayOf(".#...", "..#..", "...#.", "...#.", "...#.", "..#..", ".#..."),
        '#' to arrayOf(".#.#.", ".#.#.", "#####", ".#.#.", "#####", ".#.#.", ".#.#."),
        '+' to arrayOf(".....", "..#..", "..#..", "#####", "..#..", "..#..", "....."),
        '_' to arrayOf(".....", ".....", ".....", ".....", ".....", ".....", "#####"),
        '?' to arrayOf(".###.", "#...#", "....#", "...#.", "..#..", ".....", "..#.."),
        '!' to arrayOf("..#..", "..#..", "..#..", "..#..", "..#..", ".....", "..#.."),
        ',' to arrayOf(".....", ".....", ".....", ".....", "..#..", "..#..", ".#..."),
        '=' to arrayOf(".....", ".....", "#####", ".....", "#####", ".....", "....."),
        '%' to arrayOf("##..#", "##.#.", "...#.", "..#..", ".#...", ".#.##", "#..##")
    )

    private val fallback = glyphs.getValue('?')

    fun glyph(c: Char): Array<String> = glyphs[c.uppercaseChar()] ?: fallback

    fun supports(c: Char): Boolean = glyphs.containsKey(c.uppercaseChar())

    /** Width in pixels of [text] drawn at [scale] (includes no trailing gap). */
    fun textWidth(text: String, scale: Int): Int {
        if (text.isEmpty()) return 0
        val s = scale.coerceAtLeast(1)
        return (text.length * (GLYPH_WIDTH + 1) - 1) * s
    }

    fun textHeight(scale: Int): Int = GLYPH_HEIGHT * scale.coerceAtLeast(1)

    /** Draws [text] with its top-left at ([x], [y]) into an ARGB buffer of [width] x [height]. */
    fun draw(
        pixels: IntArray,
        width: Int,
        height: Int,
        text: String,
        x: Int,
        y: Int,
        scale: Int,
        color: Int
    ) {
        val s = scale.coerceAtLeast(1)
        var cursor = x
        for (ch in text) {
            val g = glyph(ch)
            for (row in 0 until GLYPH_HEIGHT) {
                val line = g[row]
                for (col in 0 until GLYPH_WIDTH) {
                    if (line[col] != '#') continue
                    val px0 = cursor + col * s
                    val py0 = y + row * s
                    for (dy in 0 until s) {
                        val py = py0 + dy
                        if (py < 0 || py >= height) continue
                        val base = py * width
                        for (dx in 0 until s) {
                            val px = px0 + dx
                            if (px < 0 || px >= width) continue
                            pixels[base + px] = color
                        }
                    }
                }
            }
            cursor += (GLYPH_WIDTH + 1) * s
        }
    }
}
