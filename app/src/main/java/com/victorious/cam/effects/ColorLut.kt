package com.victorious.cam.effects

/**
 * A 3D colour lookup table. [data] holds size³ RGB triples in 0..1, red changing fastest,
 * then green, then blue (the .cube order).
 */
class ColorLut(val size: Int, val data: FloatArray, val title: String? = null) {
    init {
        require(size in MIN_SIZE..MAX_SIZE) { "LUT size must be ${MIN_SIZE}..${MAX_SIZE}, was ${size}" }
        require(data.size == size * size * size * 3) { "LUT needs ${size * size * size * 3} values, has ${data.size}" }
    }

    /** Trilinear lookup of (r, g, b) in 0..1; writes the result into [out] (3 floats). */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val max = (size - 1).toFloat()
        val fr = r.coerceIn(0f, 1f) * max
        val fg = g.coerceIn(0f, 1f) * max
        val fb = b.coerceIn(0f, 1f) * max
        val r0 = fr.toInt().coerceAtMost(size - 2)
        val g0 = fg.toInt().coerceAtMost(size - 2)
        val b0 = fb.toInt().coerceAtMost(size - 2)
        val tr = fr - r0
        val tg = fg - g0
        val tb = fb - b0
        for (ch in 0 until 3) {
            val c000 = at(r0, g0, b0, ch)
            val c100 = at(r0 + 1, g0, b0, ch)
            val c010 = at(r0, g0 + 1, b0, ch)
            val c110 = at(r0 + 1, g0 + 1, b0, ch)
            val c001 = at(r0, g0, b0 + 1, ch)
            val c101 = at(r0 + 1, g0, b0 + 1, ch)
            val c011 = at(r0, g0 + 1, b0 + 1, ch)
            val c111 = at(r0 + 1, g0 + 1, b0 + 1, ch)
            val c00 = c000 + (c100 - c000) * tr
            val c10 = c010 + (c110 - c010) * tr
            val c01 = c001 + (c101 - c001) * tr
            val c11 = c011 + (c111 - c011) * tr
            val c0 = c00 + (c10 - c00) * tg
            val c1 = c01 + (c11 - c01) * tg
            out[ch] = c0 + (c1 - c0) * tb
        }
    }

    private fun at(r: Int, g: Int, b: Int, ch: Int): Float = data[((b * size + g) * size + r) * 3 + ch]

    companion object {
        const val MIN_SIZE = 2
        const val MAX_SIZE = 65

        fun identity(size: Int): ColorLut {
            val d = FloatArray(size * size * size * 3)
            val max = (size - 1).toFloat()
            var i = 0
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
                d[i++] = r / max
                d[i++] = g / max
                d[i++] = b / max
            }
            return ColorLut(size, d, "identity")
        }
    }
}

/** Parser for Adobe/Resolve .cube 3D LUT files (LUT_3D_SIZE, DOMAIN_MIN/MAX, TITLE). */
object CubeLutParser {
    /** Largest .cube text accepted, so a wrong file cannot exhaust memory. */
    const val MAX_CHARS = 8 * 1024 * 1024

    fun parse(text: String): ColorLut {
        require(text.length <= MAX_CHARS) { "LUT file is too large" }
        var size = -1
        var title: String? = null
        val min = floatArrayOf(0f, 0f, 0f)
        val max = floatArrayOf(1f, 1f, 1f)
        var values: FloatArray? = null
        var count = 0
        text.lineSequence().forEachIndexed { index, raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            val parts = line.split(Regex("\\s+"))
            val lineNo = index + 1
            when (parts[0].uppercase()) {
                "TITLE" -> {
                    title = line.substringAfter(' ').trim().trim('"')
                }
                "LUT_3D_SIZE" -> {
                    size = parts.getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("Bad LUT_3D_SIZE on line ${lineNo}")
                    require(size in ColorLut.MIN_SIZE..ColorLut.MAX_SIZE) { "Unsupported LUT_3D_SIZE ${size}" }
                    values = FloatArray(size * size * size * 3)
                }
                "LUT_1D_SIZE" -> throw IllegalArgumentException("1D LUTs are not supported; use a 3D .cube")
                "DOMAIN_MIN" -> readTriple(parts, lineNo).copyInto(min)
                "DOMAIN_MAX" -> readTriple(parts, lineNo).copyInto(max)
                "LUT_1D_INPUT_RANGE", "LUT_3D_INPUT_RANGE" -> {
                    val lo = parts.getOrNull(1)?.toFloatOrNull() ?: 0f
                    val hi = parts.getOrNull(2)?.toFloatOrNull() ?: 1f
                    min.fill(lo); max.fill(hi)
                }
                else -> {
                    val v = values ?: throw IllegalArgumentException("Data before LUT_3D_SIZE on line ${lineNo}")
                    val t = readTriple(parts, lineNo, offset = 0)
                    require(count + 3 <= v.size) { "Too many LUT entries (line ${lineNo})" }
                    for (ch in 0 until 3) {
                        val span = max[ch] - min[ch]
                        require(span > 0f) { "DOMAIN_MAX must be above DOMAIN_MIN" }
                        v[count++] = ((t[ch] - min[ch]) / span).coerceIn(0f, 1f)
                    }
                }
            }
        }
        val v = values ?: throw IllegalArgumentException("Missing LUT_3D_SIZE")
        val got = count / 3
        val want = v.size / 3
        require(count == v.size) { "LUT has ${got} entries, expected ${want}" }
        return ColorLut(size, v, title)
    }

    private fun readTriple(parts: List<String>, lineNo: Int, offset: Int = 1): FloatArray {
        val out = FloatArray(3)
        for (i in 0 until 3) {
            out[i] = parts.getOrNull(offset + i)?.toFloatOrNull()?.takeIf { it.isFinite() }
                ?: throw IllegalArgumentException("Expected three numbers on line ${lineNo}")
        }
        return out
    }
}

/**
 * A [ColorLut] baked into a flat integer table indexed by quantised RGB, so applying it to a
 * frame is one array read per pixel. [bits] = 6 gives 64 levels per channel (262,144 entries,
 * 1 MB); inputs are rounded to the nearest level, outputs are exact for that level.
 */
class LutTable private constructor(val bits: Int, private val table: IntArray) {
    private val levels = 1 shl bits
    private val index = IntArray(256) { (it * (levels - 1) + 127) / 255 }

    fun map(argb: Int): Int {
        val r = index[(argb shr 16) and 0xFF]
        val g = index[(argb shr 8) and 0xFF]
        val b = index[argb and 0xFF]
        return (argb and -0x1000000) or table[(b * levels + g) * levels + r]
    }

    fun apply(pixels: IntArray, count: Int = pixels.size) {
        for (i in 0 until count) pixels[i] = map(pixels[i])
    }

    companion object {
        fun bake(lut: ColorLut, intensity: Float, bits: Int = 6): LutTable {
            require(bits in 4..7) { "bits must be 4..7" }
            val k = intensity.coerceIn(0f, 1f)
            val levels = 1 shl bits
            val max = (levels - 1).toFloat()
            val table = IntArray(levels * levels * levels)
            val out = FloatArray(3)
            var i = 0
            for (b in 0 until levels) for (g in 0 until levels) for (r in 0 until levels) {
                val ir = r / max
                val ig = g / max
                val ib = b / max
                lut.sample(ir, ig, ib, out)
                val orr = ir + (out[0] - ir) * k
                val og = ig + (out[1] - ig) * k
                val ob = ib + (out[2] - ib) * k
                table[i++] = (to8(orr) shl 16) or (to8(og) shl 8) or to8(ob)
            }
            return LutTable(bits, table)
        }

        private fun to8(v: Float): Int = Math.round(v * 255f).coerceIn(0, 255)
    }
}
