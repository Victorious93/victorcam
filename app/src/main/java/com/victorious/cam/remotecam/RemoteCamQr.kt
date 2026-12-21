package com.victorious.cam.remotecam

import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..10,
 * up to 271 UTF-8 bytes). Zero external dependencies and fully JVM-testable.
 */
object RemoteCamQr {

    data class Matrix(val size: Int, val modules: BooleanArray) {
        operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Matrix) return false
            return size == other.size && modules.contentEquals(other.modules)
        }

        override fun hashCode(): Int = 31 * size + modules.contentHashCode()
    }

    private data class VersionSpec(
        val version: Int,
        val dataCodewords: Int,
        val ecPerBlock: Int,
        val group1Blocks: Int,
        val group1Data: Int,
        val group2Blocks: Int = 0,
        val group2Data: Int = 0,
        val alignCenters: IntArray
    ) {
        val size: Int get() = 4 * version + 17
    }

    private val SPECS = arrayOf(
        VersionSpec(1, 19, 7, 1, 19, 0, 0, intArrayOf()),
        VersionSpec(2, 34, 10, 1, 34, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 55, 15, 1, 55, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 80, 20, 1, 80, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 108, 26, 1, 108, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 136, 18, 2, 68, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 156, 20, 2, 78, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 194, 24, 2, 97, 0, 0, intArrayOf(6, 24, 42)),
        VersionSpec(9, 232, 30, 2, 116, 0, 0, intArrayOf(6, 26, 46)),
        VersionSpec(10, 274, 18, 2, 68, 2, 69, intArrayOf(6, 28, 50))
    )

    /** Encodes [text] into a QR [Matrix]. Returns null if [text] is empty or exceeds v10-L capacity. */
    fun encode(text: String): Matrix? {
        if (text.isEmpty()) return null
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val spec = SPECS.firstOrNull { s ->
            val countBits = if (s.version <= 9) 8 else 16
            val neededBits = 4 + countBits + payload.size * 8
            neededBits <= s.dataCodewords * 8
        } ?: return null

        val dataBytes = buildDataCodewords(payload, spec)
        val interleaved = addEccAndInterleave(dataBytes, spec)

        val size = spec.size
        val isFunction = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)

        drawFunctionPatterns(spec, baseModules, isFunction)
        drawCodewords(size, interleaved, baseModules, isFunction)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (mask in 0..7) {
            val candidate = baseModules.copyOf()
            applyMask(size, mask, candidate, isFunction)
            drawFormatBits(size, mask, candidate)
            if (spec.version >= 7) drawVersionBits(spec.version, size, candidate)
            val penalty = penaltyScore(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        // bestMask already applied to bestModules
        val _unused = bestMask
        return Matrix(size, bestModules)
    }

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpec): ByteArray {
        val totalBits = spec.dataCodewords * 8
        val bits = BooleanArray(totalBits)
        var pos = 0
        fun putBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits[pos++] = ((value ushr i) and 1) != 0
            }
        }
        // Byte mode indicator: 0100
        putBits(0b0100, 4)
        // Character count
        val countBits = if (spec.version <= 9) 8 else 16
        putBits(payload.size, countBits)
        for (b in payload) putBits(b.toInt() and 0xFF, 8)
        // Terminator (up to 4 zero bits)
        val term = minOf(4, totalBits - pos)
        pos += term
        // Pad to byte boundary
        while (pos % 8 != 0) pos++
        // Pad codewords 0xEC, 0x11 alternating
        var padToggle = false
        while (pos < totalBits) {
            putBits(if (padToggle) 0x11 else 0xEC, 8)
            padToggle = !padToggle
        }
        val out = ByteArray(spec.dataCodewords)
        for (i in out.indices) {
            var v = 0
            for (b in 0..7) {
                v = (v shl 1) or if (bits[i * 8 + b]) 1 else 0
            }
            out[i] = v.toByte()
        }
        return out
    }

    internal fun reedSolomonCompute(data: ByteArray, ecLen: Int): ByteArray {
        val gen = rsGenerator(ecLen)
        val rem = ByteArray(ecLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor (rem[0].toInt() and 0xFF)
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            for (j in 0 until ecLen) {
                rem[j] = ((rem[j].toInt() and 0xFF) xor gfMul(gen[j], factor)).toByte()
            }
        }
        return rem
    }

    private fun rsGenerator(degree: Int): IntArray {
        val coeffs = IntArray(degree)
        coeffs[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                coeffs[j] = gfMul(coeffs[j], root)
                if (j + 1 < degree) coeffs[j] = coeffs[j] xor coeffs[j + 1]
            }
            root = gfMul(root, 0x02)
        }
        return coeffs
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var r = 0
        repeat(8) {
            if ((y and 1) != 0) r = r xor x
            val hi = x and 0x80
            x = (x shl 1) and 0xFF
            if (hi != 0) x = x xor 0x1D // 0x11D mod 256
            y = y ushr 1
        }
        return r
    }

    private fun addEccAndInterleave(data: ByteArray, spec: VersionSpec): ByteArray {
        val blocks = mutableListOf<ByteArray>()
        val eccs = mutableListOf<ByteArray>()
        var offset = 0
        repeat(spec.group1Blocks) {
            val slice = data.copyOfRange(offset, offset + spec.group1Data)
            offset += spec.group1Data
            blocks += slice
            eccs += reedSolomonCompute(slice, spec.ecPerBlock)
        }
        repeat(spec.group2Blocks) {
            val slice = data.copyOfRange(offset, offset + spec.group2Data)
            offset += spec.group2Data
            blocks += slice
            eccs += reedSolomonCompute(slice, spec.ecPerBlock)
        }
        val maxData = maxOf(spec.group1Data, spec.group2Data)
        val totalBytes = spec.dataCodewords + (spec.group1Blocks + spec.group2Blocks) * spec.ecPerBlock
        val out = ByteArray(totalBytes)
        var k = 0
        for (i in 0 until maxData) {
            for (blk in blocks) {
                if (i < blk.size) out[k++] = blk[i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in eccs) {
                out[k++] = ec[i]
            }
        }
        return out
    }

    private fun drawFunctionPatterns(spec: VersionSpec, m: BooleanArray, fn: BooleanArray) {
        val size = spec.size
        fun setFn(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                m[y * size + x] = dark
                fn[y * size + x] = true
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            setFn(6, i, i % 2 == 0)
            setFn(i, 6, i % 2 == 0)
        }

        // 3 Finder patterns + separators
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist != 4
                    setFn(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment patterns
        val centers = spec.alignCenters
        for (i in centers.indices) {
            for (j in centers.indices) {
                if ((i == 0 && j == 0) ||
                    (i == 0 && j == centers.lastIndex) ||
                    (i == centers.lastIndex && j == 0)
                ) continue
                val cx = centers[i]
                val cy = centers[j]
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFn(cx + dx, cy + dy, dist != 1)
                    }
                }
            }
        }

        // Reserve format info areas + dark module
        for (i in 0..8) {
            if (i != 6) {
                setFn(8, i, false)
                setFn(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFn(size - 1 - i, 8, false)
            if (i < 7) setFn(8, size - 1 - i, false)
        }
        setFn(8, size - 8, true) // Dark module

        // Reserve version info areas for v7+
        if (spec.version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    setFn(size - 11 + j, i, false)
                    setFn(i, size - 11 + j, false)
                }
            }
        }
    }

    private fun drawCodewords(size: Int, data: ByteArray, m: BooleanArray, fn: BooleanArray) {
        var bitIdx = 0
        val totalBits = data.size * 8
        var right = size - 1
        var upward = true
        while (right >= 1) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val x = right - dx
                    if (!fn[y * size + x]) {
                        val dark = if (bitIdx < totalBits) {
                            ((data[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else false
                        m[y * size + x] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(size: Int, mask: Int, m: BooleanArray, fn: BooleanArray) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (fn[y * size + x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) m[y * size + x] = !m[y * size + x]
            }
        }
    }

    internal fun formatBitsForLevelL(mask: Int): Int {
        // EC Level L = 01
        val data = (0b01 shl 3) or (mask and 0b111)
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun drawFormatBits(size: Int, mask: Int, m: BooleanArray) {
        val bits = formatBitsForLevelL(mask)
        fun bit(i: Int) = ((bits ushr i) and 1) != 0

        for (i in 0..5) m[i * size + 8] = bit(i)
        m[7 * size + 8] = bit(6)
        m[8 * size + 8] = bit(7)
        m[8 * size + 7] = bit(8)
        for (i in 9..14) m[8 * size + (14 - i)] = bit(i)

        for (i in 0..7) m[8 * size + (size - 1 - i)] = bit(i)
        for (i in 8..14) m[(size - 15 + i) * size + 8] = bit(i)
        m[(size - 8) * size + 8] = true
    }

    private fun drawVersionBits(version: Int, size: Int, m: BooleanArray) {
        var rem = version
        repeat(12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        val bits = (version shl 12) or rem
        for (i in 0 until 18) {
            val dark = ((bits ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            m[b * size + a] = dark
            m[a * size + b] = dark
        }
    }

    private fun penaltyScore(size: Int, m: BooleanArray): Int {
        var score = 0
        // Rule 1: runs of 5+ same color in rows and columns
        for (y in 0 until size) {
            var run = 1
            for (x in 1 until size) {
                if (m[y * size + x] == m[y * size + x - 1]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else run = 1
            }
        }
        for (x in 0 until size) {
            var run = 1
            for (y in 1 until size) {
                if (m[y * size + x] == m[(y - 1) * size + x]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else run = 1
            }
        }
        // Rule 2: 2x2 blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m[y * size + x]
                if (c == m[y * size + x + 1] && c == m[(y + 1) * size + x] && c == m[(y + 1) * size + x + 1]) {
                    score += 3
                }
            }
        }
        return score
    }
}
