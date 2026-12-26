package app.event_scope.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class QueryTest {
    private val q = AnalyticsQuery(
        sources = listOf("d"),
        range = DateRange.RelativeDays(30),
        filter = FilterNode.And(listOf(FilterNode.Condition(FilterTarget.Field("f"), FilterOp.EQ, listOf("x")), FilterNode.Or(emptyList()))),
        measures = listOf(Measure(ValueRef.RecordDuration, Aggregation.SUM, "Total")),
        groupBy = listOf(Dimension.Time(TimeBucket.WEEK)),
        transforms = listOf(Transform.MovingAverage(7)),
    )

    @Test fun jsonRoundTrip() {
        val json = Json.encodeToString(q)
        assertEquals(q, Json.decodeFromString<AnalyticsQuery>(json))
    }

    @Test fun groupByMaxTwo() {
        assertFailsWith<IllegalArgumentException> { q.copy(groupBy = List(3) { Dimension.Tag }) }
    }
}
