package app.event_scope.core.analytics

import app.event_scope.core.model.*
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max

/** Turns a declarative query into a [ResultTable]. Pure Kotlin: no Android imports allowed in this module. */
fun interface AnalyticsEngine {
    suspend fun run(query: AnalyticsQuery): ResultTable
}

/** Drill-down: the records behind one row of a result table. */
interface DrillDown {
    /** IDs of the records that contribute to the row with these dimension keys; empty keys for an ungrouped query. */
    suspend fun recordsFor(query: AnalyticsQuery, keys: List<String>): List<String>
}

/**
 * Pipeline: source -> filter -> slice by time bucket -> group -> measures -> transforms -> table.
 * [zone] is only used for relative ranges and for enumerating empty buckets; records are always bucketed in their own zone.
 */
class AnalyticsEngineImpl(
    private val source: RecordSource,
    private val clock: Clock,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : AnalyticsEngine, DrillDown {

    override suspend fun recordsFor(query: AnalyticsQuery, keys: List<String>): List<String> {
        val now = clock.nowMillis()
        val (from, to) = resolveRange(query.range, now)
        val records = source.records(query.sources, from, to, needsOf(query)).filter { FilterEvaluator.matches(query.filter, it) }
        return Run(query, records, from, to, now).drill(keys)
    }

    override suspend fun run(query: AnalyticsQuery): ResultTable {
        val now = clock.nowMillis()
        val (from, to) = resolveRange(query.range, now)
        val records = source.records(query.sources, from, to, needsOf(query)).filter { FilterEvaluator.matches(query.filter, it) }
        return Run(query, records, from, to, now).execute()
    }

    private fun resolveRange(r: DateRange, now: Long): Pair<Long?, Long?> = r.resolve(now, zone)

    /** One record in one group; a record can appear in several groups (time slices, tags, MULTI_SELECT options). */
    private class Alt(val key: String, val portionSec: Double?, val counts: Boolean, val timeStart: Long?)
    private class Item(val record: EngineRecord, val keys: List<String>, val portionSec: Double?, val counts: Boolean, val timeStart: Long?)

    private inner class Run(
        val q: AnalyticsQuery, val records: List<EngineRecord>, val from: Long?, val to: Long?, val now: Long,
    ) {
        val opts = q.options
        val timeIdx = q.groupBy.indexOfFirst { it is Dimension.Time }
        val timeBucket = (q.groupBy.getOrNull(timeIdx) as? Dimension.Time)?.bucket
        val split = opts.boundaryMode == BoundaryMode.SPLIT && timeIdx >= 0 &&
            q.measures.any { it.agg == Aggregation.SUM && it.value is ValueRef.RecordDuration }
        val cache = BucketCache()
        /** One shared list per key, so grouping 100,000 items does not allocate and hash 100,000 lists. */
        val keyLists = HashMap<String, List<String>>()
        val inProgress = HashSet<String>()
        val missing = HashSet<String>()

        fun execute(): ResultTable {
            val labels = q.measures.map { it.label.ifBlank { it.agg.name.lowercase() } }
            val dims = q.groupBy.map(::dimName)
            val items = records.flatMap(::itemsFor)
            // An empty dataset is an empty table, never an exception and never a page of zero rows.
            if (items.isEmpty()) return ResultTable(dims, labels, emptyList())

            val groups = items.groupBy { it.keys }
            val fill = fillKeys(items)
            val keys = (groups.keys + fill.keys.map { listOf(it) }).distinct().sortedWith(keyComparator)
            val rows = keys.map { k ->
                val g = groups[k].orEmpty()
                val ts = g.firstNotNullOfOrNull { it.timeStart } ?: fill[k.singleOrNull()]
                Row(k, q.measures.map { m -> evaluate(m, g, ts) }, ts)
            }
            Transforms.apply(rows, q.transforms, timeIdx)
            return ResultTable(
                dims, labels, rows.map { ResultRow(it.keys, it.values) },
                ResultMeta(excludedInProgress = inProgress.size, excludedMissingValues = missing.size),
            )
        }

        /** Records in one group; a record that only overlaps a bucket (a split duration) counts as behind it too. */
        /** Records behind the row with [keys]; fewer keys than group-bys (a stacked bar column) match every row that starts with them. */
        fun drill(keys: List<String>): List<String> =
            records.flatMap(::itemsFor).filter { it.keys.take(keys.size) == keys && (it.counts || (it.portionSec ?: 0.0) > 0.0) }
                .map { it.record.id }.distinct()

        // ---- slicing and grouping -------------------------------------------------------------------------

        fun inRange(t: Long) = (from == null || t >= from) && (to == null || t < to)

        fun effectiveEnd(r: EngineRecord): Long? =
            r.endAt ?: if (opts.includeInProgress && r.isDuration) now else null

        fun itemsFor(r: EngineRecord): List<Item> {
            val z = r.zone(zone)
            val startIn = inRange(r.startAt)
            val end = effectiveEnd(r)
            val overlaps = r.isDuration && end != null && (from == null || end > from) && (to == null || r.startAt < to)
            if (!startIn && !(split && overlaps)) return emptyList()
            if (!split && q.groupBy.size == 1 && timeIdx == 0) { // by one time bucket, no splitting: the common widget
                val e = cache.lookup(z, timeBucket!!, r.startAt)
                return listOf(Item(r, keyLists.getOrPut(e.key) { listOf(e.key) }, null, startIn, e.startMs))
            }
            val altLists = q.groupBy.mapIndexed { i, d ->
                if (i == timeIdx) timeAlts(timeBucket!!, r, z, startIn, end) else otherAlts(d, r, z)
            }
            var combos: List<List<Alt>> = listOf(emptyList())
            for (alts in altLists) combos = combos.flatMap { c -> alts.map { c + it } }
            return combos.map { c ->
                val t = c.getOrNull(timeIdx)
                Item(r, c.map { it.key }, t?.portionSec, c.all { it.counts }, t?.timeStart)
            }
        }

        fun timeAlts(b: TimeBucket, r: EngineRecord, z: ZoneId, startIn: Boolean, end: Long?): List<Alt> {
            val startZdt = Instant.ofEpochMilli(r.startAt).atZone(z)
            if (!(split && end != null)) {
                val e = cache.lookup(z, b, r.startAt)
                return listOf(Alt(e.key, null, startIn, e.startMs))
            }
            // Durations split across buckets (SUM): each bucket gets the part of the interval inside it and the range.
            val out = ArrayList<Alt>()
            var cur = Buckets.truncate(startZdt, b)
            var first = true
            while (true) {
                val next = Buckets.next(cur, b)
                val curMs = cur.toInstant().toEpochMilli()
                val nextMs = next.toInstant().toEpochMilli()
                val lo = maxOf(r.startAt, curMs, from ?: Long.MIN_VALUE)
                val hi = minOf(end, nextMs, to ?: Long.MAX_VALUE)
                if (hi > lo || (first && startIn)) {
                    out += Alt(Buckets.key(cur, b), max(0L, hi - lo) / 1000.0, first && startIn, curMs)
                }
                if (nextMs >= end) break
                first = false
                cur = next
            }
            return out
        }

        fun otherAlts(d: Dimension, r: EngineRecord, z: ZoneId): List<Alt> {
            val zdt = Instant.ofEpochMilli(r.startAt).atZone(z)
            val keys: List<String> = when (d) {
                is Dimension.Time -> error("handled by timeAlts")
                Dimension.HourOfDay -> listOf(String.format(Locale.ROOT, "%02d", zdt.hour))
                Dimension.Weekday -> listOf(zdt.dayOfWeek.value.toString())
                is Dimension.SelectOption ->
                    r.values.filter { it.fieldId == d.fieldId }.mapNotNull { it.optionId }.distinct().ifEmpty { listOf(NONE) }
                Dimension.Tag -> r.tagIds.sorted().ifEmpty { listOf(NONE) }
                Dimension.EventType -> listOf(r.definitionId)
                is Dimension.NumericRange ->
                    r.values.filter { it.fieldId == d.fieldId }.mapNotNull { it.num }
                        .map { num(floor(it / d.width) * d.width) }.distinct().ifEmpty { listOf(NONE) }
            }
            return keys.map { Alt(it, null, true, null) }
        }

        /** Buckets that should exist even with no records: key -> bucket start (null when not a time dimension). */
        fun fillKeys(items: List<Item>): Map<String, Long?> {
            if (!opts.emptyBuckets) return emptyMap()
            return when (val d = q.groupBy.singleOrNull()) {
                is Dimension.Time -> {
                    val b = d.bucket
                    // Without a range, enumerate in the zone of the earliest record so its bucket is not shifted.
                    val earliest = records.minBy { it.startAt }
                    val fillZone = if (from != null) zone else earliest.zone(zone)
                    val lo = from ?: earliest.startAt
                    val hi = to ?: (records.maxOf { it.startAt } + 1)
                    val out = LinkedHashMap<String, Long?>()
                    var cur = Buckets.truncate(Instant.ofEpochMilli(lo).atZone(fillZone), b)
                    while (cur.toInstant().toEpochMilli() < hi && out.size < MAX_FILL) {
                        out.putIfAbsent(Buckets.key(cur, b), cur.toInstant().toEpochMilli())
                        cur = Buckets.next(cur, b)
                    }
                    out
                }
                Dimension.HourOfDay -> (0..23).associate { String.format(Locale.ROOT, "%02d", it) to null }
                Dimension.Weekday -> (1..7).associate { it.toString() to null }
                else -> emptyMap()
            }
        }

        // ---- measures --------------------------------------------------------------------------------------

        fun durationSec(r: EngineRecord): Double? {
            if (!r.isDuration) return null
            val end = r.endAt ?: if (opts.includeInProgress) now else {
                inProgress += r.id
                return null
            }
            return max(0L, end - r.startAt) / 1000.0
        }

        fun evaluate(m: Measure, items: List<Item>, timeStart: Long?): Double? {
            val countable = items.filter { it.counts }
            val emptyValue = if (items.isEmpty()) 0.0 else null
            return when (m.agg) {
                Aggregation.EVENTS_PER_DAY -> if (items.isEmpty()) 0.0 else countable.size / groupDays(timeStart)
                Aggregation.AVG_INTERVAL -> {
                    val starts = countable.map { it.record.startAt }.sorted()
                    if (starts.size < 2) null else starts.zipWithNext { a, b -> (b - a) / 1000.0 }.average()
                }
                Aggregation.TIME_SINCE_LAST ->
                    countable.maxOfOrNull { it.record.startAt }?.let { max(0L, now - it) / 1000.0 }
                Aggregation.OVERLAP -> if (items.isEmpty()) 0.0 else overlap(countable)
                else -> when (val v = m.value) {
                    ValueRef.Records -> when (m.agg) {
                        Aggregation.COUNT -> countable.size.toDouble()
                        Aggregation.DISTINCT_COUNT -> countable.map { it.record.id }.toSet().size.toDouble()
                        else -> emptyValue
                    }
                    ValueRef.RecordDuration -> {
                        val useSplit = m.agg == Aggregation.SUM && split
                        val pool = if (useSplit) items else countable
                        val vals = pool.mapNotNull { if (useSplit && it.portionSec != null) it.portionSec else durationSec(it.record) }
                        numeric(m.agg, vals, vals.toSet().size, pool.isEmpty())
                    }
                    is ValueRef.FieldValueRef -> {
                        val fv = countable.flatMap { item ->
                            item.record.values.filter { it.fieldId == v.fieldId }.also { if (it.isEmpty()) missing += item.record.id }
                        }
                        val nums = fv.mapNotNull { it.num ?: it.bool?.let { b -> if (b) 1.0 else 0.0 } }
                        val distinct = fv.map { it.num ?: it.text ?: it.bool ?: it.optionId }.toSet().size
                        if (m.agg == Aggregation.COUNT) fv.size.toDouble() else numeric(m.agg, nums, distinct, countable.isEmpty())
                    }
                }
            }
        }

        /** Missing values are excluded, never 0; an empty bucket (no records at all) is 0 for SUM. */
        fun numeric(agg: Aggregation, vals: List<Double>, distinct: Int, poolEmpty: Boolean): Double? = when (agg) {
            Aggregation.COUNT -> vals.size.toDouble()
            Aggregation.DISTINCT_COUNT -> distinct.toDouble()
            Aggregation.SUM -> if (vals.isNotEmpty()) vals.sum() else if (poolEmpty) 0.0 else null
            Aggregation.AVERAGE -> vals.takeIf { it.isNotEmpty() }?.average()
            Aggregation.MIN -> vals.minOrNull()
            Aggregation.MAX -> vals.maxOrNull()
            Aggregation.MEDIAN -> vals.takeIf { it.isNotEmpty() }?.sorted()?.let { s ->
                if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
            }
            else -> null
        }

        /** Seconds during which two records of the same type run at once: total duration minus their union. */
        fun overlap(items: List<Item>): Double {
            var total = 0.0
            for ((_, same) in items.map { it.record }.groupBy { it.definitionId }) {
                val spans = same.mapNotNull { r -> effectiveEnd(r)?.takeIf { r.isDuration }?.let { r.startAt to it } }.sortedBy { it.first }
                var union = 0L
                var curStart = 0L
                var curEnd = Long.MIN_VALUE
                for ((s, e) in spans) {
                    if (curEnd == Long.MIN_VALUE || s > curEnd) {
                        if (curEnd != Long.MIN_VALUE) union += curEnd - curStart
                        curStart = s; curEnd = e
                    } else curEnd = max(curEnd, e)
                }
                if (curEnd != Long.MIN_VALUE) union += curEnd - curStart
                total += (spans.sumOf { it.second - it.first } - union) / 1000.0
            }
            return total
        }

        fun groupDays(timeStart: Long?): Double {
            val b = timeBucket
            if (b != null && timeStart != null) return Buckets.days(b, Instant.ofEpochMilli(timeStart).atZone(zone))
            if (from != null && to != null) return max(1.0, (to - from) / DAY_MS.toDouble())
            val lo = records.minOf { it.startAt }
            val hi = records.maxOf { it.startAt }
            return floor((hi - lo) / DAY_MS.toDouble()) + 1
        }
    }

    private fun dimName(d: Dimension) = when (d) {
        is Dimension.Time -> "time:${d.bucket.name.lowercase()}"
        Dimension.HourOfDay -> "hourOfDay"
        Dimension.Weekday -> "weekday"
        is Dimension.SelectOption -> "option:${d.fieldId}"
        Dimension.Tag -> "tag"
        Dimension.EventType -> "eventType"
        is Dimension.NumericRange -> "range:${d.fieldId}"
    }

    private fun num(d: Double) = if (d == floor(d)) d.toLong().toString() else d.toString()

    private val keyComparator = Comparator<List<String>> { a, b ->
        for (i in 0 until minOf(a.size, b.size)) {
            val c = KeyOrder.compare(a[i], b[i])
            if (c != 0) return@Comparator c
        }
        a.size.compareTo(b.size)
    }

    companion object {
        const val NONE = "(none)"
        private const val DAY_MS = 86_400_000L
        private const val MAX_FILL = 20_000
    }
}
