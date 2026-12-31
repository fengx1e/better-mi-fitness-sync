package com.mifitness.miclient.gps

import com.mifitness.miclient.fds.unwrapFdsBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class IndoorSportHeartRateTest {
    private val start = 1_750_000_000L

    private fun record(vararg values: Int): ByteArray {
        val bytes = ByteArray(23 + values.size * 4)
        fun u32(off: Int, v: Long) {
            repeat(4) { bytes[off + it] = (v ushr (8 * it)).toByte() }
        }
        u32(0, start - 1)
        byteArrayOf(32, 4, 8, 0, -1, -69).copyInto(bytes, 4)
        u32(10, values.size.toLong())
        u32(14, start)
        bytes[18] = 0x7f
        u32(19, values.size.toLong())
        values.forEachIndexed { i, bpm ->
            bytes[23 + i * 4] = bpm.toByte()
            bytes[24 + i * 4] = 99 // unrelated field must never be treated as a reading
        }
        return bytes
    }

    private fun parse(bytes: ByteArray) = IndoorSportHeartRate.parse(bytes, start - 1, start, start + 6, 32)

    @Test fun acceptsQuotedAndPlainTransport() {
        assertEquals("AB-c_9", unwrapFdsBody("  \"AB-c_9\" \n"))
        assertEquals("AB-c_9", unwrapFdsBody("AB-c_9"))
        assertFails { unwrapFdsBody("\"unfinished") }
    }

    @Test fun timestampComesFromSegmentAndMissingSecondsAreNeverCompacted() {
        val rows = parse(record(0, 24, 123, 0, 251, 121, 120, 189))
        assertEquals(listOf(2L, 5L, 6L), rows.map { it.timeSec - start })
        assertEquals(listOf(123.0, 121.0, 120.0), rows.map { it.value })
    }

    @Test fun rejectsTruncationUnknownMaskOrAnotherReportEvenIfPayloadLooksPlausible() {
        val bytes = record(109, 110, 121, 121, 122)
        for (index in listOf(0, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 18, 19, 22)) {
            assertTrue(parse(bytes.copyOf().apply { this[index]++ }).isEmpty(), "header byte $index")
        }
        for (len in 0 until bytes.size) assertTrue(parse(bytes.copyOf(len)).isEmpty())
        assertTrue(parse(bytes + byteArrayOf(110, 110, 110, 110)).isEmpty())
    }
}
