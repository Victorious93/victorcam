package com.victorious.cam.controller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPresetCodecTest {
    private fun book(vararg p: QuickPreset): QuickPresetBook = p.fold(QuickPresetBook()) { b, x -> b.with(x) }

    @Test
    fun emptyBookRoundTrips() {
        val text = QuickPresetCodec.encode(QuickPresetBook())
        assertEquals(QuickPresetCodec.HEADER, text)
        assertEquals(QuickPresetBook(), QuickPresetCodec.decode(text))
    }

    @Test
    fun nullBlankOrWrongHeaderDecodeToEmpty() {
        assertEquals(QuickPresetBook(), QuickPresetCodec.decode(null))
        assertEquals(QuickPresetBook(), QuickPresetCodec.decode("  "))
        assertEquals(QuickPresetBook(), QuickPresetCodec.decode("VCQP9\nP\t0\tx\t1"))
    }

    @Test
    fun presetsRoundTripWithSettings() {
        val b = book(
            QuickPreset(0, "Demo loop", mapOf("source.kind" to "LOOPING_CLIP", "source.uri" to "content://x/y.mp4"), 111L),
            QuickPreset(4, "Cam", mapOf("source.kind" to "IMAGE"), 222L)
        )
        val back = QuickPresetCodec.decode(QuickPresetCodec.encode(b))
        assertEquals(b, back)
        assertNull(back[1])
    }

    @Test
    fun awkwardCharactersSurvive() {
        val settings = mapOf(
            "overlay.text" to "100% = a\tb\nc\r d",
            "source.url" to "rtmp://h/app?a=1&b=2%20x"
        )
        val b = book(QuickPreset(2, "Name = 50%\tweird\nname", settings, 5L))
        assertEquals(b, QuickPresetCodec.decode(QuickPresetCodec.encode(b)))
    }

    @Test
    fun unknownFutureKeysArePreserved() {
        val settings = mapOf("effects.blur" to "0.7", "stream.rtmp" to "rtmp://x/live", "source.kind" to "IMAGE")
        val b = book(QuickPreset(1, "Future", settings, 1L))
        assertEquals(settings, QuickPresetCodec.decode(QuickPresetCodec.encode(b))[1]!!.settings)
    }

    @Test
    fun damagedLinesAreSkippedNotFatal() {
        val text = listOf(
            QuickPresetCodec.HEADER,
            "garbage",
            "P\t9\tOutOfRange\t1",
            "P\tx\tBadSlot\t1",
            "P\t1\tBad%ZZescape\t1",
            "P\t3\tGood\t7\tsource.kind=IMAGE\t=novalue\tnoequals\tk=%2",
            "P\t0\tAlso good\tnot-a-number"
        ).joinToString("\n")
        val b = QuickPresetCodec.decode(text)
        assertEquals(setOf(0, 3), b.slots.filterNotNull().map { it.slot }.toSet())
        assertEquals(mapOf("source.kind" to "IMAGE"), b[3]!!.settings)
        assertEquals(0L, b[0]!!.updatedAt)
    }

    @Test
    fun blankNameFallsBackToDefault() {
        val b = QuickPresetCodec.decode("${QuickPresetCodec.HEADER}\nP\t2\t\t1")
        assertEquals("Preset 3", b[2]!!.name)
    }

    @Test
    fun laterLineForTheSameSlotWins() {
        val b = QuickPresetCodec.decode("${QuickPresetCodec.HEADER}\nP\t0\tfirst\t1\nP\t0\tsecond\t2")
        assertEquals("second", b[0]!!.name)
    }

    @Test
    fun bookIsFixedAtFiveSlotsAndClearWorks() {
        assertEquals(5, QuickPresetBook.SLOT_COUNT)
        assertEquals(5, QuickPresetBook().slots.size)
        val b = book(QuickPreset(3, "x", emptyMap()))
        assertTrue(b.cleared(3)[3] == null)
        assertEquals(b, b.cleared(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun slotOutOfRangeIsRejected() {
        QuickPreset(5, "nope", emptyMap())
    }

    @Test(expected = IllegalArgumentException::class)
    fun bookNeedsExactlyFiveSlots() {
        QuickPresetBook(List(4) { null })
    }
}
