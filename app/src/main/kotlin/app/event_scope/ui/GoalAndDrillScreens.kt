@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.core.model.Comparator
import app.event_scope.core.model.Period
import app.event_scope.dashboard.*
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsButtonKind
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

@Composable
fun GoalEditorScreen(onDone: () -> Unit, vm: GoalEditorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    LaunchedEffect(s.saved) { if (s.saved) onDone() }
    if (s.loading) return
    var confirm by remember { mutableStateOf(false) }
    var datePicking by remember { mutableStateOf(false) }
    val typeName = s.types.firstOrNull { it.meta.id == s.typeId }?.name.orEmpty()
    val autoName = typeName + " – " + aggLabel(s.measure.agg)
    val seconds = vm.isSeconds(s)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(s.name, { v -> vm.change { it.copy(name = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.goal_name)) }, placeholder = { Text(autoName) })
                Text(stringResource(R.string.goal_type), color = c.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.types.forEach { t -> OpsFilterChip(s.typeId == t.meta.id, { vm.change { it.copy(typeId = t.meta.id, measure = MeasureChoice(MeasureChoice.Kind.RECORDS)) } }, { Text(t.name) }) }
                }
                if (s.typeId != null) MeasurePicker(s.measure, valueOptions(s.types.filter { it.meta.id == s.typeId }, s.fields)) { m -> vm.change { it.copy(measure = m) } }
            }
        }
        OpsPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.goal_period), color = c.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Period.DAY to R.string.period_day_label, Period.WEEK to R.string.period_week_label, Period.MONTH to R.string.period_month_label).forEach { (p, l) ->
                        OpsFilterChip(s.period == p, { vm.change { it.copy(period = p) } }, { Text(stringResource(l)) })
                    }
                }
                Text(stringResource(R.string.goal_rule), color = c.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Comparator.AT_LEAST to R.string.cmp_at_least, Comparator.AT_MOST to R.string.cmp_at_most, Comparator.EQUALS to R.string.cmp_equals).forEach { (cmp, l) ->
                        OpsFilterChip(s.comparator == cmp, { vm.change { it.copy(comparator = cmp) } }, { Text(stringResource(l)) })
                    }
                }
                OutlinedTextField(
                    s.target, { v -> vm.change { it.copy(target = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = s.error == "target",
                    label = { Text(stringResource(if (seconds) R.string.goal_target_hours else R.string.goal_target)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.goal_start), color = c.muted, fontSize = 12.sp)
                    OpsButton(DateUtils.formatDateTime(LocalContext.current, s.start.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR), { datePicking = true })
                }
                Text(stringResource(R.string.goal_start_hint), color = c.muted, fontSize = 11.sp)
            }
        }
        if (s.error == "type") Text(stringResource(R.string.goal_err_type), color = c.red, fontSize = 13.sp)
        if (s.error == "target") Text(stringResource(R.string.goal_err_target), color = c.red, fontSize = 13.sp)
        OpsButton(stringResource(R.string.form_save), { if (s.isNew) vm.save(autoName) else confirm = true }, kind = OpsButtonKind.Primary)
        if (!s.isNew) OpsButton(stringResource(R.string.editor_delete_goal), vm::delete, kind = OpsButtonKind.Danger)
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.goal_recalc_title)) },
        text = { Text(stringResource(R.string.goal_recalc_text)) },
        confirmButton = { TextButton({ confirm = false; vm.save(autoName) }) { Text(stringResource(R.string.form_save)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (datePicking) DateDialog(s.start, { datePicking = false }) { day -> vm.change { it.copy(start = day) } }
}

/** The records behind a tapped chart element; tapping one edits it, and the list refreshes when it changes. */
@Composable
fun DrillScreen(onOpen: (String) -> Unit, vm: DrillViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    if (s.loading) return
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text(s.title, color = c.textStrong, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        if (s.rows.isEmpty()) item { OpsPanel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.drill_empty), color = c.muted, fontSize = 13.sp) } }
        items(s.rows, key = { it.record.meta.id }) { row ->
            val r = row.record
            OpsPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(r.meta.id) }) {
                    Text(row.name, color = c.textStrong, fontSize = 14.sp)
                    val whenText = DateUtils.formatDateTime(context, r.startAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
                    val end = r.endAt
                    val detail = if (row.isDuration) (if (end == null) stringResource(R.string.form_in_progress) else formatDuration((end - r.startAt) / 1000)) else null
                    Text(listOfNotNull(whenText, detail).joinToString(" · "), color = c.muted, fontSize = 12.sp)
                }
            }
        }
        if (s.truncated) item { Text(stringResource(R.string.drill_truncated, DrillViewModel.LIMIT), color = c.muted, fontSize = 11.sp) }
    }
}
