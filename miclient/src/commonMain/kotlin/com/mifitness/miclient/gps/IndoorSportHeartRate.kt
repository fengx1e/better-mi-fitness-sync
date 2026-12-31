package com.mifitness.miclient.gps

/**
 * Mi indoor RECORD, protocol 8, format 4. Only this validated one-second layout
 * is eligible for set alignment. Do not scan arbitrary bytes for plausible BPM.
 *
 * A server data ID is followed by reserved byte, field mask, count, segment time,
 * item mask, repeated count and four-byte rows. The first byte is HR. Zero and
 * invalid readings still occupy their second. The file can end before the summary.
 */
object IndoorSportHeartRate {
    const val PROTOCOL = 8
    private const val HEADER = 23
    private const val STRIDE = 4

    fun parse(
        data: ByteArray,
        reportTime: Long,
        start: Long,
        end: Long,
        timezone: Int,
    ): List<SportRecordBinary.TimedValue> {
        if (data.size < HEADER || start <= 0 || end <= start) return emptyList()
        fun u8(i: Int) = data[i].toInt() and 255
        fun u32(i: Int) = u8(i).toLong() or (u8(i + 1).toLong() shl 8) or
            (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)
        // Reject a different workout before interpreting this layout's field masks.
        if (u32(0) != reportTime || data[4].toInt() != timezone || u32(14) != start) return emptyList()
        if (u8(5) != 4 || u8(6) != PROTOCOL || u8(7) != 0) return emptyList()
        if (u8(8) != 0xff || u8(9) != 0xbb || u8(18) != 0x7f) return emptyList()

        val count = u32(10)
        if (count !in 1L..86400L || count != u32(19) || HEADER + count * STRIDE != data.size.toLong()) {
            return emptyList()
        }
        return buildList {
            for (i in 0 until count.toInt()) {
                val time = start + i
                if (time > end) break
                val bpm = u8(HEADER + i * STRIDE)
                if (bpm in 25..240) add(SportRecordBinary.TimedValue(time, bpm.toDouble()))
            }
        }
    }
}
