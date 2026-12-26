package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.EventFormViewModel
import app.event_scope.capture.FieldUi
import app.event_scope.capture.Input
import app.event_scope.core.model.EventMode
import app.event_scope.core.model.FieldType
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsButtonKind
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun errorText(code: String): String = stringResource(
    when (code) {
        "required" -> R.string.err_required
        "bad_value" -> R.string.err_bad_value
        "too_long" -> R.string.err_too_long
        "out_of_range" -> R.string.err_out_of_range
        "option_unavailable" -> R.string.err_option_unavailable
        "end_before_start" -> R.string.err_end_before_start
        else -> R.string.err_generic
    },
)

/** Generated event form (new record for a type, or an existing record). */
@Composable
fun EventFormScreen(onDone: (startedTimer: Boolean) -> Unit, vm: EventFormViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    LaunchedEffect(s.saved) { if (s.saved) onDone(s.startedTimer) }
    val def = s.definition
    if (s.loading || def == null) return

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth(), title = def.name) {
            if (def.mode == EventMode.DURATION && !s.editing) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    listOf(true to R.string.form_timer, false to R.string.form_past).forEachIndexed { i, (timer, label) ->
                        SegmentedButton(
                            selected = s.timerMode == timer, onClick = { vm.setTimerMode(timer) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(stringResource(label)) }
                    }
                }
            }
            DateTimeRow(stringResource(if (def.mode == EventMode.POINT) R.string.form_when else R.string.form_start), s.startAt, vm::setStart)
            if (def.mode == EventMode.DURATION && (!s.timerMode || s.editing)) {
                val end = s.endAt
                if (end != null) {
                    DateTimeRow(stringResource(R.string.form_end), end, { vm.setEnd(it) })
                } else {
                    Text(stringResource(R.string.form_in_progress), color = c.orange, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    OpsButton(stringResource(R.string.form_set_end), { vm.setEnd(maxOf(s.startAt, System.currentTimeMillis())) }, Modifier.padding(top = 4.dp))
                }
            }
            s.errors[null]?.let { Text(errorText(it), color = c.red, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
        }

        if (s.fields.any { !it.field.archived }) {
            OpsPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    s.fields.filter { !it.field.archived }.forEach { ui ->
                        FieldInput(ui, s.inputs[ui.field.meta.id] ?: Input(), s.errors[ui.field.meta.id]) { vm.setInput(ui.field.meta.id, it) }
                    }
                }
            }
        }

        OpsPanel(Modifier.fillMaxWidth()) {
            OutlinedTextField(s.notes, vm::setNotes, label = { Text(stringResource(R.string.form_notes)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            OutlinedTextField(
                s.tags, vm::setTags, label = { Text(stringResource(R.string.form_tags)) }, supportingText = { Text(stringResource(R.string.form_tags_hint)) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
            )
        }
        OpsButton(stringResource(if (s.editing) R.string.form_save else if (def.mode == EventMode.DURATION && s.timerMode) R.string.form_start_timer else R.string.form_log), vm::save, kind = OpsButtonKind.Primary)
    }
}

@Composable
private fun FieldInput(ui: FieldUi, input: Input, error: String?, onChange: (Input) -> Unit) {
    val f = ui.field
    val c = Ops.colors
    val unit = f.config.unit?.takeIf { f.type == FieldType.NUMBER }
    val title = f.name + (unit?.let { " ($it)" } ?: "") + if (f.required) " *" else ""
    Column {
        when (f.type) {
            FieldType.TEXT -> OutlinedTextField(input.text, { onChange(input.copy(text = it)) }, label = { Text(title) }, modifier = Modifier.fillMaxWidth(), isError = error != null)
            FieldType.NUMBER, FieldType.DURATION -> OutlinedTextField(
                input.text, { onChange(input.copy(text = it)) },
                label = { Text(if (f.type == FieldType.DURATION) title + " " + stringResource(R.string.form_minutes) else title) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                modifier = Modifier.fillMaxWidth(), isError = error != null,
            )
            FieldType.BOOLEAN -> {
                Text(title, color = c.text, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true to (f.config.trueLabel ?: stringResource(R.string.form_yes)), false to (f.config.falseLabel ?: stringResource(R.string.form_no))).forEach { (v, l) ->
                        OpsFilterChip(input.bool == v, { onChange(input.copy(bool = if (input.bool == v) null else v)) }, { Text(l) }, Modifier.heightIn(min = 48.dp))
                    }
                }
            }
            FieldType.RATING -> {
                Text(title, color = c.text, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..(f.config.scale ?: 5)).forEach { n ->
                        OpsFilterChip(input.rating == n, { onChange(input.copy(rating = if (input.rating == n) null else n)) }, { Text(n.toString()) }, Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp))
                    }
                }
            }
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> {
                Text(title, color = c.text, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.options.filter { !it.archived || it.meta.id in input.options }.forEach { o ->
                        val on = o.meta.id in input.options
                        OpsFilterChip(on, {
                            val next = if (f.type == FieldType.SINGLE_SELECT) (if (on) emptySet() else setOf(o.meta.id)) else if (on) input.options - o.meta.id else input.options + o.meta.id
                            onChange(input.copy(options = next))
                        }, { Text(o.label) }, Modifier.heightIn(min = 48.dp))
                    }
                }
            }
        }
        error?.let { Text(errorText(it), color = c.red, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)) }
    }
}

/** Date and time of a timestamp with two pickers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeRow(label: String, millis: Long, onChange: (Long) -> Unit) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    val zone = ZoneId.systemDefault()
    val local = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = Ops.colors.muted, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp))
        OpsButton(DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH), { dialog = "date" })
        OpsButton(DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_TIME), { dialog = "time" })
    }
    if (dialog == "date") {
        DateDialog(local.toLocalDate(), { dialog = null }) { day ->
            onChange(LocalDateTime.of(day, local.toLocalTime()).atZone(zone).toInstant().toEpochMilli())
        }
    }
    if (dialog == "time") {
        val st = rememberTimePickerState(local.hour, local.minute, is24Hour = android.text.format.DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { dialog = null },
            confirmButton = {
                TextButton({
                    onChange(LocalDateTime.of(local.toLocalDate(), java.time.LocalTime.of(st.hour, st.minute)).atZone(zone).toInstant().toEpochMilli())
                    dialog = null
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ dialog = null }) { Text(stringResource(R.string.cancel)) } },
            text = { TimeOfDayPicker(st) },
        )
    }
}

/** One-day picker. Not an AlertDialog: that one is too narrow for the calendar and squeezes its last columns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val st = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(st, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) }
}

/** The clock dial, or two number fields when the window is too short for it (a phone in landscape). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDayPicker(state: TimePickerState) {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (height < 480.dp) TimeInput(state) else TimePicker(state)
    }
}
