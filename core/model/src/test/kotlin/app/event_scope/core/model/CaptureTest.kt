package app.event_scope.core.model

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CaptureTest {
    private fun f(type: FieldType, default: String?) = field("f", type, default = default)

    @Test fun defaultsParsePerType() {
        assertEquals(listOf(FieldValue("f", num = 2.0)), FieldDefaults.parse(f(FieldType.NUMBER, "2")))
        assertEquals(listOf(FieldValue("f", num = 4.0)), FieldDefaults.parse(f(FieldType.RATING, "4.0")))
        assertEquals(listOf(FieldValue("f", bool = true)), FieldDefaults.parse(f(FieldType.BOOLEAN, "true")))
        assertEquals(listOf(FieldValue("f", text = "hi")), FieldDefaults.parse(f(FieldType.TEXT, "\"hi\"")))
        assertEquals(listOf(FieldValue("f", optionId = "o1")), FieldDefaults.parse(f(FieldType.SINGLE_SELECT, "\"o1\"")))
        assertEquals(
            listOf(FieldValue("f", optionId = "a"), FieldValue("f", optionId = "b")),
            FieldDefaults.parse(f(FieldType.MULTI_SELECT, "[\"a\",\"b\"]")),
        )
    }

    @Test fun badOrMismatchedDefaultsAreIgnored() {
        assertTrue(FieldDefaults.parse(f(FieldType.NUMBER, null)).isEmpty())
        assertTrue(FieldDefaults.parse(f(FieldType.NUMBER, "\"abc\"")).isEmpty())
        assertTrue(FieldDefaults.parse(f(FieldType.NUMBER, "{oops")).isEmpty())
        assertTrue(FieldDefaults.parse(f(FieldType.BOOLEAN, "1")).isEmpty())
    }

    @Test fun encodeRoundTrips() {
        for ((type, v) in listOf(
            FieldType.NUMBER to FieldValue("f", num = 2.5), FieldType.BOOLEAN to FieldValue("f", bool = false),
            FieldType.TEXT to FieldValue("f", text = "a \"q\""), FieldType.SINGLE_SELECT to FieldValue("f", optionId = "o"),
        )) assertEquals(listOf(v), FieldDefaults.parse(f(type, FieldDefaults.encode(listOf(v)))))
        val multi = listOf(FieldValue("f", optionId = "a"), FieldValue("f", optionId = "b"))
        assertEquals(multi, FieldDefaults.parse(f(FieldType.MULTI_SELECT, FieldDefaults.encode(multi))))
    }

    private val zone = ZoneId.of("Europe/Madrid")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    @Test fun dailyReminderFiresTodayThenTomorrow() {
        val s = ReminderSchedule(hour = 9, minute = 30)
        assertEquals(at("2026-03-10T09:30:00"), s.nextFire(at("2026-03-10T08:00:00"), zone))
        assertEquals(at("2026-03-11T09:30:00"), s.nextFire(at("2026-03-10T09:30:00"), zone)) // strictly after
        assertEquals(at("2026-03-11T09:30:00"), s.nextFire(at("2026-03-10T20:00:00"), zone))
    }

    @Test fun weekdayReminderSkipsOtherDays() {
        // 2026-03-10 is a Tuesday; only Monday (1) and Friday (5)
        val s = ReminderSchedule(hour = 7, minute = 0, weekdays = setOf(1, 5))
        assertEquals(at("2026-03-13T07:00:00"), s.nextFire(at("2026-03-10T08:00:00"), zone))
        assertEquals(at("2026-03-16T07:00:00"), s.nextFire(at("2026-03-13T08:00:00"), zone))
    }

    @Test fun reminderAcrossDstKeepsWallClockTime() {
        // Madrid DST starts 2026-03-29 at 02:00; 09:00 stays 09:00 local, the instant moves one hour
        val s = ReminderSchedule(hour = 9, minute = 0)
        val before = s.nextFire(at("2026-03-28T10:00:00"), zone)
        assertEquals(at("2026-03-29T09:00:00"), before)
        assertEquals(23 * 3_600_000L, before - at("2026-03-28T09:00:00"))
    }

    @Test fun scheduleJsonRoundTripAndValidation() {
        val s = ReminderSchedule(ReminderSchedule.Kind.IF_NOT_LOGGED, 21, 0, setOf(1, 2))
        assertEquals(s, ReminderSchedule.fromJson(s.toJson()))
        assertEquals(null, ReminderSchedule.fromJson("nope"))
        assertFailsWith<IllegalArgumentException> { ReminderSchedule(hour = 24, minute = 0) }
        assertFailsWith<IllegalArgumentException> { ReminderSchedule(hour = 1, minute = 0, weekdays = setOf(0)) }
    }
}
