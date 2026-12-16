package com.victorious.cam.controller

/**
 * A quick preset: a name and a flat, namespaced map of settings (for example `source.kind`,
 * `overlay.text`). The map is deliberately generic so effects, stream-out or any later feature can
 * add keys under their own namespace without a schema change. Unknown keys are kept as they are.
 */
data class QuickPreset(
    val slot: Int,
    val name: String,
    val settings: Map<String, String>,
    val updatedAt: Long = 0L
) {
    init {
        require(slot in 0 until QuickPresetBook.SLOT_COUNT) { "slot out of range: $slot" }
    }
}

/** Fixed number of quick slots; each is empty (null) or a [QuickPreset]. */
data class QuickPresetBook(val slots: List<QuickPreset?> = List(SLOT_COUNT) { null }) {
    init {
        require(slots.size == SLOT_COUNT) { "need exactly $SLOT_COUNT slots" }
    }

    operator fun get(slot: Int): QuickPreset? = slots.getOrNull(slot)

    fun with(preset: QuickPreset): QuickPresetBook =
        QuickPresetBook(slots.mapIndexed { i, old -> if (i == preset.slot) preset else old })

    fun cleared(slot: Int): QuickPresetBook =
        QuickPresetBook(slots.mapIndexed { i, old -> if (i == slot) null else old })

    companion object {
        const val SLOT_COUNT = 5
        fun defaultName(slot: Int) = "Preset ${slot + 1}"
    }
}

/**
 * Text codec for [QuickPresetBook]. Line based, versioned, tolerant on read: a damaged line is
 * skipped rather than losing every preset. Tokens are percent-escaped for % tab CR LF and =.
 *
 * ```
 * VCQP1
 * P<TAB>slot<TAB>name<TAB>updatedAt<TAB>key=value<TAB>key=value...
 * ```
 */
object QuickPresetCodec {
    const val HEADER = "VCQP1"

    fun encode(book: QuickPresetBook): String = buildString {
        append(HEADER)
        book.slots.filterNotNull().forEach { p ->
            append('\n')
            append("P\t").append(p.slot).append('\t').append(esc(p.name)).append('\t').append(p.updatedAt)
            p.settings.toSortedMap().forEach { (k, v) ->
                append('\t').append(esc(k)).append('=').append(esc(v))
            }
        }
    }

    fun decode(text: String?): QuickPresetBook {
        if (text.isNullOrBlank()) return QuickPresetBook()
        val lines = text.split('\n')
        if (lines.firstOrNull()?.trim() != HEADER) return QuickPresetBook()
        var book = QuickPresetBook()
        for (line in lines.drop(1)) {
            val preset = decodeLine(line) ?: continue
            book = book.with(preset)
        }
        return book
    }

    private fun decodeLine(line: String): QuickPreset? {
        val parts = line.split('\t')
        if (parts.size < 4 || parts[0] != "P") return null
        val slot = parts[1].toIntOrNull() ?: return null
        if (slot !in 0 until QuickPresetBook.SLOT_COUNT) return null
        val name = unesc(parts[2]) ?: return null
        val updatedAt = parts[3].toLongOrNull() ?: 0L
        val settings = linkedMapOf<String, String>()
        for (kv in parts.drop(4)) {
            val eq = kv.indexOf('=')
            if (eq <= 0) continue
            val k = unesc(kv.substring(0, eq)) ?: continue
            val v = unesc(kv.substring(eq + 1)) ?: continue
            settings[k] = v
        }
        return QuickPreset(slot, name.ifBlank { QuickPresetBook.defaultName(slot) }, settings, updatedAt)
    }

    internal fun esc(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) when (c) {
            '%' -> sb.append("%25")
            '\t' -> sb.append("%09")
            '\n' -> sb.append("%0A")
            '\r' -> sb.append("%0D")
            '=' -> sb.append("%3D")
            else -> sb.append(c)
        }
        return sb.toString()
    }

    /** Null when the token holds a malformed escape. */
    internal fun unesc(s: String): String? {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '%') { sb.append(c); i++; continue }
            if (i + 3 > s.length) return null
            val code = s.substring(i + 1, i + 3)
            sb.append(
                when (code.uppercase()) {
                    "25" -> '%'
                    "09" -> '\t'
                    "0A" -> '\n'
                    "0D" -> '\r'
                    "3D" -> '='
                    else -> return null
                }
            )
            i += 3
        }
        return sb.toString()
    }
}

/** Where quick presets live. Android implementation: [QuickPresetPrefs]. */
interface QuickPresetStorage {
    fun load(): QuickPresetBook
    fun save(book: QuickPresetBook)
}

/** In-memory storage for tests and previews. */
class InMemoryQuickPresetStorage(var book: QuickPresetBook = QuickPresetBook()) : QuickPresetStorage {
    override fun load(): QuickPresetBook = book
    override fun save(book: QuickPresetBook) { this.book = book }
}
