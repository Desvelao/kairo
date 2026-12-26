package app.event_scope.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.event_scope.R
import app.event_scope.core.model.DateRange
import app.event_scope.core.model.SpanUnit
import app.event_scope.ui.theme.Ops
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "Last 6 hours", or the dates of a custom range; the text a preset or the chip shows. */
@Composable
fun rangeLabel(range: DateRange): String = when (range) {
    is DateRange.RelativeSpan -> spanLabel(range)
    is DateRange.RelativeDays -> spanLabel(DateRange.RelativeSpan(range.days, SpanUnit.DAYS))
    is DateRange.Absolute -> {
        val zone = ZoneId.systemDefault()
        val from = Instant.ofEpochMilli(range.fromMillis).atZone(zone)
        val to = Instant.ofEpochMilli(range.toMillis).atZone(zone)
        if (from.toLocalTime() == LocalTime.MIDNIGHT && to.toLocalTime() == LocalTime.MIDNIGHT) {
            // Whole days: show dates only; the end is exclusive, so the last day is the day before it.
            val f = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            from.format(f) + " – " + to.minusDays(1).format(f)
        } else {
            val f = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            from.format(f) + " – " + to.format(f)
        }
    }
    DateRange.All -> stringResource(R.string.range_all)
}

@Composable
fun spanLabel(s: DateRange.RelativeSpan): String {
    val plural = when (s.unit) {
        SpanUnit.SECONDS -> R.plurals.range_last_seconds
        SpanUnit.MINUTES -> R.plurals.range_last_minutes
        SpanUnit.HOURS -> R.plurals.range_last_hours
        SpanUnit.DAYS -> R.plurals.range_last_days
        SpanUnit.MONTHS -> R.plurals.range_last_months
    }
    return pluralStringResource(plural, s.amount, s.amount)
}

fun spanUnitName(u: SpanUnit): Int = when (u) {
    SpanUnit.SECONDS -> R.string.unit_seconds
    SpanUnit.MINUTES -> R.string.unit_minutes
    SpanUnit.HOURS -> R.string.unit_hours
    SpanUnit.DAYS -> R.string.unit_days
    SpanUnit.MONTHS -> R.string.unit_months
}

/** Two steps: pick the first and last day, then the start and end time of day. Produces a local-zone [DateRange.Absolute]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomRangeDialog(initial: DateRange, onDismiss: () -> Unit, onPick: (DateRange.Absolute) -> Unit) {
    val zone = ZoneId.systemDefault()
    val now = remember { java.time.ZonedDateTime.now(zone) }
    val (initFrom, initTo) = remember(initial) {
        if (initial is DateRange.Absolute) Instant.ofEpochMilli(initial.fromMillis).atZone(zone) to Instant.ofEpochMilli(initial.toMillis).atZone(zone)
        else now.minusDays(6).toLocalDate().atStartOfDay(zone) to now
    }
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    val dates = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initFrom.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        initialSelectedEndDateMillis = initTo.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
    )
    val startTime = rememberTimePickerState(initFrom.hour, initFrom.minute, is24)
    val endTime = rememberTimePickerState(initTo.hour, initTo.minute, is24)
    var step by remember { mutableStateOf(0) }
    var invalid by remember { mutableStateOf(false) }

    fun day(ms: Long?): LocalDate? = ms?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(top = 16.dp, bottom = 8.dp)) {
                Text(stringResource(R.string.dash_range_custom_title), fontSize = 22.sp, color = Ops.colors.textStrong, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                if (step == 0) {
                    DateRangePicker(dates, Modifier.weight(1f, fill = false).heightIn(max = 520.dp), title = null, headline = null, showModeToggle = false)
                } else {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.dash_range_start_time), color = Ops.colors.muted, fontSize = 12.sp)
                        TimeInput(startTime)
                        Text(stringResource(R.string.dash_range_end_time), color = Ops.colors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        TimeInput(endTime)
                        if (invalid) Text(stringResource(R.string.dash_range_invalid), color = Ops.colors.orange, fontSize = 12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                    if (step == 0) TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
                    else TextButton({ step = 0; invalid = false }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.dash_range_back)) }
                    if (step == 0) {
                        TextButton({ step = 1 }, Modifier.heightIn(min = 48.dp), enabled = dates.selectedStartDateMillis != null) { Text(stringResource(R.string.dash_range_next)) }
                    } else TextButton({
                        val d1 = day(dates.selectedStartDateMillis) ?: return@TextButton
                        val d2 = day(dates.selectedEndDateMillis) ?: d1
                        val from = d1.atTime(LocalTime.of(startTime.hour, startTime.minute)).atZone(zone).toInstant().toEpochMilli()
                        // The end minute is inclusive: the window closes at the end of the chosen minute.
                        val to = d2.atTime(LocalTime.of(endTime.hour, endTime.minute)).plusMinutes(1).atZone(zone).toInstant().toEpochMilli()
                        if (to <= from) invalid = true else onPick(DateRange.Absolute(from, to))
                    }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
                }
            }
        }
    }
}
