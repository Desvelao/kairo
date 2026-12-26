package app.event_scope.core.model

/** Which aggregations are valid for which value. The query builder only offers these. */
object AggregationRules {
    private val numeric = setOf(
        Aggregation.COUNT, Aggregation.SUM, Aggregation.AVERAGE, Aggregation.MIN, Aggregation.MAX,
        Aggregation.MEDIAN, Aggregation.DISTINCT_COUNT,
    )
    private val derived = setOf(Aggregation.EVENTS_PER_DAY, Aggregation.AVG_INTERVAL, Aggregation.TIME_SINCE_LAST)

    fun forRecords(): Set<Aggregation> = setOf(Aggregation.COUNT, Aggregation.DISTINCT_COUNT) + derived + Aggregation.OVERLAP

    fun forDuration(): Set<Aggregation> = numeric - Aggregation.DISTINCT_COUNT + Aggregation.OVERLAP

    fun forField(type: FieldType): Set<Aggregation> = when (type) {
        FieldType.TEXT, FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> setOf(Aggregation.COUNT, Aggregation.DISTINCT_COUNT)
        // AVERAGE of a boolean is the share of true values.
        FieldType.BOOLEAN -> setOf(Aggregation.COUNT, Aggregation.AVERAGE)
        FieldType.NUMBER, FieldType.RATING, FieldType.DURATION -> numeric
    }
}
