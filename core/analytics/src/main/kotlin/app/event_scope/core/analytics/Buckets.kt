package app.event_scope.core.analytics

import app.event_scope.core.model.TimeBucket
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Calendar buckets in a record's own zone. ISO weeks start on Monday; keys sort lexicographically. */
internal object Buckets {
    private val hourFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH", Locale.ROOT)

    fun truncate(t: ZonedDateTime, b: TimeBucket): ZonedDateTime = when (b) {
        TimeBucket.HOUR -> t.truncatedTo(ChronoUnit.HOURS)
        TimeBucket.DAY -> t.toLocalDate().atStartOfDay(t.zone)
        TimeBucket.WEEK -> t.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(t.zone)
        TimeBucket.MONTH -> t.toLocalDate().withDayOfMonth(1).atStartOfDay(t.zone)
        TimeBucket.YEAR -> t.toLocalDate().withDayOfYear(1).atStartOfDay(t.zone)
    }

    /** Start of the bucket after the one starting at [start] (a truncated value). Local-calendar arithmetic, so DST-safe. */
    fun next(start: ZonedDateTime, b: TimeBucket): ZonedDateTime = when (b) {
        TimeBucket.HOUR -> start.plusHours(1)
        TimeBucket.DAY -> start.toLocalDate().plusDays(1).atStartOfDay(start.zone)
        TimeBucket.WEEK -> start.toLocalDate().plusWeeks(1).atStartOfDay(start.zone)
        TimeBucket.MONTH -> start.toLocalDate().plusMonths(1).atStartOfDay(start.zone)
        TimeBucket.YEAR -> start.toLocalDate().plusYears(1).atStartOfDay(start.zone)
    }

    fun key(t: ZonedDateTime, b: TimeBucket): String = when (b) {
        TimeBucket.HOUR -> t.format(hourFormat)
        TimeBucket.DAY -> t.toLocalDate().toString()
        TimeBucket.WEEK -> String.format(Locale.ROOT, "%04d-W%02d", t.get(IsoFields.WEEK_BASED_YEAR), t.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
        TimeBucket.MONTH -> String.format(Locale.ROOT, "%04d-%02d", t.year, t.monthValue)
        TimeBucket.YEAR -> String.format(Locale.ROOT, "%04d", t.year)
    }

    /** Length in calendar days (a 25-hour day is still one day). */
    fun days(b: TimeBucket, start: ZonedDateTime): Double = when (b) {
        TimeBucket.HOUR -> 1.0 / 24
        TimeBucket.DAY -> 1.0
        TimeBucket.WEEK -> 7.0
        TimeBucket.MONTH -> start.toLocalDate().lengthOfMonth().toDouble()
        TimeBucket.YEAR -> start.toLocalDate().lengthOfYear().toDouble()
    }
}

/**
 * Bucket keys by local day (or hour): a dataset covers a few thousand distinct days, so the key string and the bucket
 * start are worked out once per day instead of once per record, which is most of the cost of a query over 100,000 rows.
 */
internal class BucketCache {
    class Entry(val key: String, val startMs: Long)

    private val byZone = HashMap<ZoneId, Array<HashMap<Long, Entry>>>()

    fun lookup(zone: ZoneId, bucket: TimeBucket, ms: Long): Entry {
        val local = ms + zone.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds * 1000L
        val unit = if (bucket == TimeBucket.HOUR) 3_600_000L else 86_400_000L
        val maps = byZone.getOrPut(zone) { Array(TimeBucket.entries.size) { HashMap() } }
        return maps[bucket.ordinal].getOrPut(Math.floorDiv(local, unit)) {
            val z = Instant.ofEpochMilli(ms).atZone(zone)
            Entry(Buckets.key(z, bucket), Buckets.truncate(z, bucket).toInstant().toEpochMilli())
        }
    }
}
