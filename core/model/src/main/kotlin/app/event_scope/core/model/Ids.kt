package app.event_scope.core.model

import kotlin.random.Random

/** Source of new row IDs. Injected so tests are deterministic. */
fun interface IdGenerator {
    fun newId(): String
}

/** Source of the current time in UTC epoch millis. */
fun interface Clock {
    fun nowMillis(): Long
}

/** UUIDv7: 48-bit millisecond timestamp, version 7, variant 10, 74 random bits. */
class UuidV7Generator(
    private val clock: Clock,
    private val random: Random = Random.Default,
) : IdGenerator {
    override fun newId(): String {
        val ts = clock.nowMillis() and 0xFFFF_FFFF_FFFFL
        val hi = (ts shl 16) or 0x7000L or (random.nextLong() and 0x0FFFL)
        val lo = (random.nextLong() and 0x3FFF_FFFF_FFFF_FFFFL) or (1L shl 63)
        return "${hex(hi ushr 32, 8)}-${hex((hi ushr 16) and 0xFFFF, 4)}-${hex(hi and 0xFFFF, 4)}-" +
            "${hex(lo ushr 48, 4)}-${hex(lo and 0xFFFF_FFFF_FFFFL, 12)}"
    }

    private fun hex(v: Long, digits: Int) = v.toString(16).padStart(digits, '0')
}
