package app.event_scope.core.model

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DateRangeTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = at("2026-03-31T12:30:00")

    @Test fun rollingUnitsEndAtNow() {
        assertEquals(now - 90_000 to now, DateRange.RelativeSpan(90, SpanUnit.SECONDS).resolve(now, utc))
        assertEquals(now - 15 * 60_000 to now, DateRange.RelativeSpan(15, SpanUnit.MINUTES).resolve(now, utc))
        assertEquals(now - 6 * 3_600_000 to now, DateRange.RelativeSpan(6, SpanUnit.HOURS).resolve(now, utc))
    }

    @Test fun daysAreWholeLocalDaysIncludingToday() {
        val expected = at("2026-03-29T00:00:00") to at("2026-04-01T00:00:00")
        assertEquals(expected, DateRange.RelativeSpan(3, SpanUnit.DAYS).resolve(now, utc))
        assertEquals(expected, DateRange.RelativeDays(3).resolve(now, utc))
    }

    @Test fun monthsStartAfterTheSameDayOfThePreviousMonths() {
        assertEquals(at("2026-03-01T00:00:00") to at("2026-04-01T00:00:00"), DateRange.RelativeSpan(1, SpanUnit.MONTHS).resolve(now, utc))
        assertEquals(at("2026-01-01T00:00:00") to at("2026-04-01T00:00:00"), DateRange.RelativeSpan(3, SpanUnit.MONTHS).resolve(now, utc))
    }

    @Test fun absoluteKeepsTimeOfDayAndAllIsOpen() {
        val a = at("2026-03-10T08:15:00")
        val b = at("2026-03-10T17:45:00")
        assertEquals(a to b, DateRange.Absolute(a, b).resolve(now, utc))
        assertEquals(null to null, DateRange.All.resolve(now, utc))
    }

    @Test fun tokensRoundTripAndRejectGarbage() {
        val spans = parseSpans("6h,7d,3mo,15min,30s,6h,0d,x,1000d")
        assertEquals(listOf("6h", "7d", "3mo", "15min", "30s"), spans.map { it.token() })
        assertNull(parseSpan("d"))
    }

    @Test fun oldRelativeDaysJsonStillDecodes() {
        val json = kotlinx.serialization.json.Json
        assertEquals(DateRange.RelativeDays(30), json.decodeFromString<DateRange>(json.encodeToString(DateRange.serializer(), DateRange.RelativeDays(30))))
        assertEquals(DateRange.RelativeSpan(2, SpanUnit.HOURS), json.decodeFromString<DateRange>(json.encodeToString(DateRange.serializer(), DateRange.RelativeSpan(2, SpanUnit.HOURS))))
    }
}
