package app.event_scope.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.core.model.*
import app.event_scope.dashboard.*
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsButtonKind
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

private const val LAST_STEP = 4

/** Guided steps: event types, what to measure, how to group, filters, visualization. Live preview from step 2 on. */
@Composable
fun WidgetEditorScreen(onDone: () -> Unit, vm: WidgetEditorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    LaunchedEffect(s.saved) { if (s.saved) onDone() }
    if (s.loading) return

    val typeName = s.types.firstOrNull { it.meta.id == s.selected.firstOrNull() }?.name.orEmpty()
    val first = s.measures.firstOrNull()
    val autoTitle = if (s.goalMode) s.goals.firstOrNull { it.meta.id == s.goalId }?.name.orEmpty()
    else listOfNotNull(typeName.takeIf { it.isNotEmpty() }, first?.let { aggLabel(it.agg) }).joinToString(" – ")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val stepNames = listOf(R.string.step_source, R.string.step_measure, R.string.step_group, R.string.step_filters, R.string.step_viz)
        Text(stringResource(R.string.step_of, s.step + 1, LAST_STEP + 1, stringResource(stepNames[s.step])), color = c.textStrong, fontSize = 14.sp)

        // Live preview from step 2 onward (and always for the goal ring).
        if (!s.goalMode && s.step >= 1 && s.query != null) {
            val q = s.query!!
            val ready = s.preview as? WidgetState.Ready
            OpsPanel(Modifier.fillMaxWidth(), title = s.title.ifBlank { autoTitle }.ifBlank { null }) {
                if (ready == null) Text(stringResource(R.string.widget_loading), color = c.muted, fontSize = 12.sp)
                else {
                    val widget = Widget(SyncMeta("preview", 0, 0, null, ""), "", s.title, s.viz ?: VizType.TABLE, q, "{}", s.size)
                    WidgetBody(WidgetUi(widget, s.appearance, ready, q), ready, s.labels, 110.dp) { }
                }
            }
        }

        OpsPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (s.step) {
                    0 -> SourceStep(s, vm)
                    1 -> MeasuresStep(s, vm)
                    2 -> GroupStep(s, vm)
                    3 -> FiltersStep(s, vm)
                    else -> VizStep(s, vm, autoTitle)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.step > 0) OpsButton(stringResource(R.string.step_back), { vm.go(if (s.goalMode && s.step == LAST_STEP) 0 else s.step - 1) })
            val canNext = if (s.goalMode) s.goalId != null else s.selected.isNotEmpty()
            if (s.step < LAST_STEP) OpsButton(stringResource(R.string.step_next), { vm.go(if (s.goalMode) LAST_STEP else s.step + 1) }, enabled = canNext)
            else OpsButton(stringResource(R.string.form_save), { vm.save(autoTitle) }, enabled = canNext && (s.goalMode || s.viz != null), kind = OpsButtonKind.Primary)
        }
    }
}

@Composable
private fun SourceStep(s: WidgetEditorState, vm: WidgetEditorViewModel) {
    val c = Ops.colors
    if (s.isNew) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpsFilterChip(!s.goalMode, { vm.change { it.copy(goalMode = false, viz = null) } }, { Text(stringResource(R.string.kind_chart)) })
            OpsFilterChip(s.goalMode, { vm.change { it.copy(goalMode = true, viz = VizType.GOAL_RING) } }, { Text(stringResource(R.string.kind_goal_ring)) })
        }
    }
    if (s.goalMode) {
        if (s.goals.isEmpty()) Text(stringResource(R.string.kind_goal_none), color = c.muted, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.goals.forEach { g -> OpsFilterChip(s.goalId == g.meta.id, { vm.change { it.copy(goalId = g.meta.id) } }, { Text(g.name) }) }
        }
        return
    }
    Text(stringResource(R.string.source_hint), color = c.muted, fontSize = 12.sp)
    if (s.types.isEmpty()) Text(stringResource(R.string.record_empty), color = c.muted, fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        s.types.forEach { t ->
            val id = t.meta.id
            OpsFilterChip(id in s.selected, {
                vm.change { st ->
                    val next = if (id in st.selected) st.selected - id else st.selected + id
                    // changing the first type changes the fields on offer, so the measure and group start again
                    if (next.firstOrNull() != st.selected.firstOrNull()) st.copy(selected = next, measures = listOf(MeasureChoice(MeasureChoice.Kind.RECORDS)), group = GroupChoice(), group2 = GroupChoice(), filters = emptyList())
                    else st.copy(selected = next)
                }
            }, { Text(t.name) })
        }
    }
}

@Composable
private fun MeasuresStep(s: WidgetEditorState, vm: WidgetEditorViewModel) {
    val values = valueOptions(s.types.filter { it.meta.id in s.selected }, s.fields)
    s.measures.forEachIndexed { i, m ->
        MeasurePicker(m, values) { n -> vm.change { st -> st.copy(measures = st.measures.mapIndexed { j, old -> if (j == i) n else old }) } }
        if (s.measures.size > 1) OpsButton(stringResource(R.string.editor_remove), { vm.change { st -> st.copy(measures = st.measures.filterIndexed { j, _ -> j != i }) } })
    }
    if (s.measures.size < 3) OpsButton(stringResource(R.string.measure_add), { vm.change { it.copy(measures = it.measures + MeasureChoice(MeasureChoice.Kind.RECORDS)) } })
    Text(stringResource(R.string.measure_multi_hint), color = Ops.colors.muted, fontSize = 11.sp)
}

@Composable
private fun GroupStep(s: WidgetEditorState, vm: WidgetEditorViewModel) {
    val c = Ops.colors
    Text(stringResource(R.string.group_by), color = c.muted, fontSize = 12.sp)
    GroupChips(s, s.group, null) { g -> vm.change { it.copy(group = g, group2 = if (g.kind == GroupKind.NONE || it.group2.sameAs(g)) GroupChoice() else it.group2) } }
    if (s.group.kind == GroupKind.NUMERIC_RANGE) WidthField(s.group.width) { w -> vm.change { it.copy(group = it.group.copy(width = w)) } }
    if (s.group.kind != GroupKind.NONE) {
        Text(stringResource(R.string.group_then), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        GroupChips(s, s.group2, s.group) { g -> vm.change { it.copy(group2 = g) } }
        if (s.group2.kind == GroupKind.NUMERIC_RANGE) WidthField(s.group2.width) { w -> vm.change { it.copy(group2 = it.group2.copy(width = w)) } }
        Text(stringResource(R.string.group_then_hint), color = c.muted, fontSize = 11.sp)
    }
    Text(stringResource(R.string.range_title), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(7, 30, 90, 365, null).forEach { n ->
            OpsFilterChip(s.keepRange == null && s.rangeDays == n, { vm.change { it.copy(rangeDays = n, keepRange = null) } }, { Text(if (n == null) stringResource(R.string.range_all) else stringResource(R.string.dash_days, n)) })
        }
    }
}

private fun GroupChoice.sameAs(o: GroupChoice) = kind == o.kind && (kind != GroupKind.OPTION && kind != GroupKind.NUMERIC_RANGE || fieldId == o.fieldId)

/** The group-by choices; [other] is the choice already made in the other slot, which cannot be picked twice. */
@Composable
private fun GroupChips(s: WidgetEditorState, current: GroupChoice, other: GroupChoice?, onPick: (GroupChoice) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun chip(label: String, g: GroupChoice) {
            if (other != null && g.kind != GroupKind.NONE && g.sameAs(other)) return
            OpsFilterChip(current.sameAs(g) && (g.kind != GroupKind.TIME || current.bucket == g.bucket), { onPick(g) }, { Text(label) })
        }
        @Composable fun time(b: TimeBucket, label: Int) = chip(stringResource(label), GroupChoice(GroupKind.TIME, b))
        chip(stringResource(R.string.group_none), GroupChoice())
        // a second time bucket next to a first one would only repeat it
        if (other?.kind != GroupKind.TIME) { time(TimeBucket.DAY, R.string.group_day); time(TimeBucket.WEEK, R.string.group_week); time(TimeBucket.MONTH, R.string.group_month) }
        chip(stringResource(R.string.dim_hour), GroupChoice(GroupKind.HOUR_OF_DAY))
        chip(stringResource(R.string.dim_weekday), GroupChoice(GroupKind.WEEKDAY))
        if (s.selected.size > 1) chip(stringResource(R.string.dim_type), GroupChoice(GroupKind.EVENT_TYPE))
        chip(stringResource(R.string.dim_tag), GroupChoice(GroupKind.TAG))
        s.fields.filter { it.type == FieldType.SINGLE_SELECT || it.type == FieldType.MULTI_SELECT }.forEach {
            chip(it.name, GroupChoice(GroupKind.OPTION, fieldId = it.meta.id))
        }
        s.fields.filter { it.type == FieldType.NUMBER }.forEach {
            chip(stringResource(R.string.group_histogram, it.name), GroupChoice(GroupKind.NUMERIC_RANGE, fieldId = it.meta.id, width = current.takeIf { c -> c.kind == GroupKind.NUMERIC_RANGE }?.width ?: 10.0))
        }
    }
}

@Composable
private fun WidthField(width: Double, onChange: (Double) -> Unit) {
    OutlinedTextField(
        formatNumber(width), { v -> v.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let(onChange) },
        singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.histogram_width)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun FiltersStep(s: WidgetEditorState, vm: WidgetEditorViewModel) {
    val c = Ops.colors
    Text(stringResource(R.string.filters_hint), color = c.muted, fontSize = 12.sp)
    fun toggle(kind: FilterChoice.Kind, fieldId: String?, value: String) = vm.change { st ->
        val existing = st.filters.firstOrNull { it.kind == kind && it.fieldId == fieldId }
        val values = (existing?.values ?: emptySet()).let { if (value in it) it - value else it + value }
        val rest = st.filters.filter { it !== existing }
        st.copy(filters = if (values.isEmpty()) rest else rest + FilterChoice(kind, fieldId, values))
    }
    s.fields.filter { it.type == FieldType.SINGLE_SELECT || it.type == FieldType.MULTI_SELECT }.forEach { f ->
        Text(f.name, color = c.text, fontSize = 13.sp)
        val on = s.filters.firstOrNull { it.kind == FilterChoice.Kind.OPTION && it.fieldId == f.meta.id }?.values.orEmpty()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.options[f.meta.id].orEmpty().filter { !it.archived }.forEach { o -> OpsFilterChip(o.meta.id in on, { toggle(FilterChoice.Kind.OPTION, f.meta.id, o.meta.id) }, { Text(o.label) }) }
        }
    }
    if (s.tags.isNotEmpty()) {
        Text(stringResource(R.string.dim_tag), color = c.text, fontSize = 13.sp)
        val on = s.filters.firstOrNull { it.kind == FilterChoice.Kind.TAG }?.values.orEmpty()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.tags.forEach { t -> OpsFilterChip(t.meta.id in on, { toggle(FilterChoice.Kind.TAG, null, t.meta.id) }, { Text(t.name) }) }
        }
    }
    if (s.fields.none { it.type == FieldType.SINGLE_SELECT || it.type == FieldType.MULTI_SELECT } && s.tags.isEmpty()) {
        Text(stringResource(R.string.filters_none_available), color = c.muted, fontSize = 13.sp)
    }
}

@Composable
private fun VizStep(s: WidgetEditorState, vm: WidgetEditorViewModel, autoTitle: String) {
    val c = Ops.colors
    if (!s.goalMode) {
        val allowed = s.query?.let { VizRules.allowed(it) }.orEmpty()
        Text(stringResource(R.string.viz_title), color = c.muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            allowed.forEach { v -> OpsFilterChip(s.viz == v, { vm.change { it.copy(viz = v) } }, { Text(vizLabel(v)) }) }
        }
        if (allowed.size < 5) Text(stringResource(R.string.viz_only_fitting), color = c.muted, fontSize = 11.sp)
    }
    OutlinedTextField(s.title, { v -> vm.change { it.copy(title = v) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.widget_title)) }, placeholder = { Text(autoTitle) })
    Text(stringResource(R.string.widget_size), color = c.muted, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WidgetSize.entries.forEach { z -> OpsFilterChip(s.size == z, { vm.change { it.copy(size = z) } }, { Text(z.name) }) }
    }
    if (!s.goalMode) {
        SwitchLine(stringResource(R.string.widget_pin_range), s.appearance.pinRange) { v -> vm.change { it.copy(appearance = it.appearance.copy(pinRange = v)) } }
        if (s.viz == VizType.KPI) {
            SwitchLine(stringResource(R.string.widget_compare), s.appearance.compare) { v -> vm.change { it.copy(appearance = it.appearance.copy(compare = v)) } }
            SwitchLine(stringResource(R.string.widget_sparkline), s.appearance.sparkline) { v -> vm.change { it.copy(appearance = it.appearance.copy(sparkline = v)) } }
        }
        if (s.viz == VizType.PIE) SwitchLine(stringResource(R.string.widget_donut), s.appearance.donut) { v -> vm.change { it.copy(appearance = it.appearance.copy(donut = v)) } }
        if (s.viz == VizType.LINE) SwitchLine(stringResource(R.string.widget_compare_line), s.appearance.compareLine) { v -> vm.change { it.copy(appearance = it.appearance.copy(compareLine = v)) } }
        if (s.viz == VizType.GAUGE) {
            NumberField(stringResource(R.string.widget_gauge_min), s.appearance.gaugeMin) { v -> vm.change { it.copy(appearance = it.appearance.copy(gaugeMin = v ?: 0.0)) } }
            NumberField(stringResource(R.string.widget_gauge_max), s.appearance.gaugeMax) { v -> vm.change { it.copy(appearance = it.appearance.copy(gaugeMax = v)) } }
        }
        if (s.viz in setOf(VizType.KPI, VizType.GAUGE, VizType.LINE) || (s.viz == VizType.BAR && s.query?.groupBy?.size == 1)) {
            Text(stringResource(R.string.widget_thresholds), color = c.muted, fontSize = 12.sp)
            SwitchLine(stringResource(R.string.widget_higher_worse), s.appearance.higherIsWorse) { v -> vm.change { it.copy(appearance = it.appearance.copy(higherIsWorse = v)) } }
            NumberField(stringResource(R.string.widget_warn_at), s.appearance.warnAt) { v -> vm.change { it.copy(appearance = it.appearance.copy(warnAt = v)) } }
            NumberField(stringResource(R.string.widget_bad_at), s.appearance.badAt) { v -> vm.change { it.copy(appearance = it.appearance.copy(badAt = v)) } }
        }
        if (s.viz == VizType.LINE) {
            OutlinedTextField(
                s.appearance.target?.let(::formatNumber).orEmpty(), { v -> vm.change { it.copy(appearance = it.appearance.copy(target = v.replace(',', '.').toDoubleOrNull())) } },
                singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.widget_target)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
    }
}

@Composable
private fun NumberField(label: String, value: Double?, onChange: (Double?) -> Unit) {
    OutlinedTextField(
        value?.let(::formatNumber).orEmpty(), { v -> onChange(v.replace(',', '.').toDoubleOrNull()) },
        singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ops.colors.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun vizLabel(v: VizType) = stringResource(
    when (v) {
        VizType.KPI -> R.string.viz_kpi; VizType.LINE -> R.string.viz_line; VizType.BAR -> R.string.viz_bar
        VizType.PIE -> R.string.viz_pie; VizType.TABLE -> R.string.viz_table; VizType.GOAL_RING -> R.string.viz_goal_ring
        VizType.HEATMAP -> R.string.viz_heatmap; VizType.GAUGE -> R.string.viz_gauge
    },
)
