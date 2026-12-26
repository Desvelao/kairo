package app.event_scope.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.event_scope.R
import app.event_scope.core.model.Aggregation
import app.event_scope.dashboard.MeasureChoice
import app.event_scope.dashboard.ValueOption
import app.event_scope.dashboard.allowedAggregations
import app.event_scope.ui.theme.Ops

@Composable
fun aggLabel(a: Aggregation): String = stringResource(
    when (a) {
        Aggregation.COUNT -> R.string.agg_count
        Aggregation.SUM -> R.string.agg_sum
        Aggregation.AVERAGE -> R.string.agg_average
        Aggregation.MIN -> R.string.agg_min
        Aggregation.MAX -> R.string.agg_max
        Aggregation.MEDIAN -> R.string.agg_median
        Aggregation.DISTINCT_COUNT -> R.string.agg_distinct
        Aggregation.EVENTS_PER_DAY -> R.string.agg_per_day
        Aggregation.AVG_INTERVAL -> R.string.agg_interval
        Aggregation.TIME_SINCE_LAST -> R.string.agg_since_last
        Aggregation.OVERLAP -> R.string.agg_overlap
    },
)

@Composable
fun valueLabel(v: ValueOption): String = when (v.kind) {
    MeasureChoice.Kind.RECORDS -> stringResource(R.string.measure_records)
    MeasureChoice.Kind.DURATION -> stringResource(R.string.measure_duration)
    MeasureChoice.Kind.FIELD -> v.name
}

/** What to measure (events, duration or a field) and how; only aggregations valid for that value are offered. */
@Composable
fun MeasurePicker(choice: MeasureChoice, values: List<ValueOption>, onChange: (MeasureChoice) -> Unit) {
    val c = Ops.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.measure_value), color = c.muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { v ->
                val on = v.kind == choice.kind && v.fieldId == choice.fieldId
                OpsFilterChip(on, {
                    val allowed = allowedAggregations(v.kind, v.type)
                    onChange(MeasureChoice(v.kind, v.fieldId, if (choice.agg in allowed) choice.agg else allowed.first()))
                }, { Text(valueLabel(v)) })
            }
        }
        val type = values.firstOrNull { it.kind == choice.kind && it.fieldId == choice.fieldId }?.type
        Text(stringResource(R.string.measure_how), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            allowedAggregations(choice.kind, type).forEach { a -> OpsFilterChip(choice.agg == a, { onChange(choice.copy(agg = a)) }, { Text(aggLabel(a)) }) }
        }
    }
}
