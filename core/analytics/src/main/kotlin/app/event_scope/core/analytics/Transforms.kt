package app.event_scope.core.analytics

import app.event_scope.core.model.Transform
import kotlin.math.abs

internal class Row(val keys: List<String>, var values: List<Double?>, val timeStart: Long?)

/**
 * Transforms run in order over every measure column. Rows are split into series by every dimension except the time
 * one (or all but the last when there is no time dimension) and keep their sorted order within a series.
 */
internal object Transforms {
    fun apply(rows: List<Row>, transforms: List<Transform>, timeIdx: Int) {
        if (rows.isEmpty() || transforms.isEmpty()) return
        val series = rows.indices.groupBy { i ->
            val k = rows[i].keys
            if (timeIdx >= 0) k.filterIndexed { j, _ -> j != timeIdx } else k.dropLast(1)
        }.values
        val cols = rows.map { it.values.toMutableList() }
        val measureCount = rows.first().values.size
        for (t in transforms) for (s in series) for (m in 0 until measureCount) {
            val out = one(t, s.map { cols[it][m] }, s.map { rows[it].timeStart })
            s.forEachIndexed { j, i -> cols[i][m] = out[j] }
        }
        rows.forEachIndexed { i, r -> r.values = cols[i] }
    }

    private fun one(t: Transform, input: List<Double?>, times: List<Long?>): List<Double?> = when (t) {
        is Transform.MovingAverage -> input.indices.map { i ->
            val w = input.subList(maxOf(0, i - t.window.coerceAtLeast(1) + 1), i + 1).filterNotNull()
            if (w.isEmpty()) null else w.average()
        }
        Transform.CumulativeSum -> {
            var running: Double? = null
            input.map { v ->
                if (v != null) running = (running ?: 0.0) + v
                running
            }
        }
        // Percent change against the previous row; null when there is no previous value or it is 0.
        Transform.PeriodOverPeriodChange -> input.indices.map { i ->
            val prev = input.getOrNull(i - 1)
            val v = input[i]
            if (v == null || prev == null || prev == 0.0) null else (v - prev) / abs(prev) * 100.0
        }
        // Seconds between this bucket's start and the previous bucket that had a value.
        Transform.TimeSincePrevious -> {
            var last: Long? = null
            input.indices.map { i ->
                val ts = times[i]
                val out = if (input[i] != null && ts != null && last != null) (ts - last!!) / 1000.0 else null
                if (input[i] != null && ts != null) last = ts
                out
            }
        }
    }
}
