package app.event_scope.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.CaptureViewModel
import app.event_scope.core.analytics.GoalStatus
import app.event_scope.core.analytics.KeyOrder
import app.event_scope.core.analytics.QueryDescriber
import app.event_scope.core.model.*
import app.event_scope.dashboard.*
import app.event_scope.ui.components.*
import app.event_scope.ui.theme.Ops
import app.event_scope.ui.theme.OpsColors
import app.event_scope.ui.theme.palette

class DashboardActions(
    val onOpenSettings: () -> Unit,
    val onAddWidget: (dashboardId: String) -> Unit,
    val onEditWidget: (String) -> Unit,
    val onDrill: (widgetId: String, keys: List<String>) -> Unit,
    val onAddGoal: (dashboardId: String) -> Unit,
    val onEditGoal: (String) -> Unit,
    val onOpenInbox: () -> Unit,
    /** Reports the shown dashboard's name so the top bar can display it. */
    val onTitle: (String?) -> Unit = {},
)

/** The dashboard: running timers, goals and widgets, all drawn from engine results. */
@Composable
fun DashboardScreen(actions: DashboardActions, vm: DashboardViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsState()
    val capture: CaptureViewModel = hiltViewModel()
    val running by capture.running.collectAsState()
    val c = Ops.colors
    androidx.compose.runtime.LaunchedEffect(ui.current?.name) { actions.onTitle(ui.current?.name) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BackupWarning(actions.onOpenSettings)
        InboxBadge(actions.onOpenInbox)
        DashboardSwitcher(ui, vm)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                var menu by remember { mutableStateOf(false) }
                var custom by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f, fill = false)) {
                    OpsChip(stringResource(R.string.dash_range), rangeLabel(ui.range), onClick = { menu = true })
                    DropdownMenu(menu, { menu = false }) {
                        ui.presets.forEach { p ->
                            DropdownMenuItem(
                                { Text(spanLabel(p)) }, { menu = false; vm.setRange(p) },
                                trailingIcon = if (ui.range == p) ({ Icon(Icons.Default.Check, stringResource(R.string.dash_range_selected)) }) else null,
                            )
                        }
                        DropdownMenuItem(
                            { Text(stringResource(R.string.dash_range_custom)) }, { menu = false; custom = true },
                            trailingIcon = if (ui.range is DateRange.Absolute) ({ Icon(Icons.Default.Check, stringResource(R.string.dash_range_selected)) }) else null,
                        )
                    }
                }
                if (custom) CustomRangeDialog(ui.range, { custom = false }) { custom = false; vm.setRange(it) }
                var filterDialog by remember { mutableStateOf(false) }
                OpsChip(stringResource(R.string.dash_filter), if (ui.filters.isEmpty) stringResource(R.string.filter_none) else stringResource(R.string.filter_count, ui.filters.count), onClick = { filterDialog = true })
                if (filterDialog) DashboardFilterDialog(ui, { filterDialog = false }) { vm.setFilters(it) }
                Box(Modifier.size(48.dp).clickable(role = Role.Button) { vm.refresh() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.refresh), tint = c.text, modifier = Modifier.size(20.dp))
                }
            }
            OpsButton(stringResource(if (ui.editMode) R.string.dash_done else R.string.dash_edit), vm::toggleEdit)
        }

        running.forEach { t ->
            OpsTimerPanel(
                label = stringResource(R.string.timer_in_progress, t.name), elapsed = liveElapsed(t.record.startAt),
                stopLabel = stringResource(R.string.stop), onStop = { capture.stop(t.record.meta.id, t.name) },
            )
        }

        androidx.compose.runtime.CompositionLocalProvider(LocalGoalLabels provides ui.labels) { GoalsPanel(ui.goals, ui.editMode, ui.current?.meta?.id, actions) }

        if (ui.loaded && ui.widgets.isEmpty() && !ui.editMode) {
            OpsPanel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.dash_empty), color = c.muted, fontSize = 13.sp) }
        }
        widgetRows(ui.widgets).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { w ->
                    WidgetCard(w, ui, actions, vm, Modifier.weight(1f))
                }
                if (row.size == 1 && row[0].widget.size == WidgetSize.S) Box(Modifier.weight(1f))
            }
        }
        if (ui.editMode) ui.current?.let { cur -> OpsButton(stringResource(R.string.dash_add_widget), { actions.onAddWidget(cur.meta.id) }) }
    }
}

/** Switch between dashboards; in edit mode also add, rename, delete and choose the default one. */
@Composable
private fun DashboardSwitcher(ui: DashboardUi, vm: DashboardViewModel) {
    val c = Ops.colors
    var naming by remember { mutableStateOf<Dashboard?>(null) } // an existing one to rename
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Dashboard?>(null) }
    var menu by remember { mutableStateOf(false) }
    val many = ui.dashboards.size > 1

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ui.dashboards.forEach { d ->
            val selected = d.meta.id == ui.current?.meta?.id
            val shape = RoundedCornerShape(8.dp)
            Row(
                Modifier.heightIn(min = 48.dp).clip(shape).border(if (selected) 2.dp else 1.dp, if (selected) c.link else c.controlBorder, shape)
                    .selectable(selected, role = Role.Tab, onClick = { vm.select(d.meta.id) }).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected) Icon(Icons.Default.Check, null, tint = c.link, modifier = Modifier.size(16.dp))
                Text(d.name, color = if (selected) c.textStrong else c.text, fontSize = 13.sp, maxLines = 1)
                if (d.isDefault) Icon(Icons.Default.Star, stringResource(R.string.dashboard_default_badge), tint = c.muted, modifier = Modifier.size(14.dp))
            }
        }
        if (ui.editMode) {
            Box(Modifier.size(48.dp).clickable(role = Role.Button) { adding = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, stringResource(R.string.dashboard_new), tint = c.link)
            }
            ui.current?.let { cur ->
                Box {
                    Box(Modifier.size(48.dp).clickable(role = Role.Button) { menu = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.dashboard_options, cur.name), tint = c.text)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.category_rename)) }, { menu = false; naming = cur })
                        if (!cur.isDefault) DropdownMenuItem({ Text(stringResource(R.string.dashboard_make_default)) }, { menu = false; vm.makeDefault(cur.meta.id) })
                        if (many) DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { menu = false; deleting = cur })
                    }
                }
            }
        }
    }

    if (adding || naming != null) {
        val target = naming
        var name by remember(target) { mutableStateOf(target?.name.orEmpty()) }
        val close = { adding = false; naming = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(if (target == null) R.string.dashboard_new else R.string.category_rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.dashboard_name)) }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton({ if (target == null) vm.createDashboard(name) else vm.renameDashboard(target.meta.id, name); close() }, enabled = name.isNotBlank()) { Text(stringResource(R.string.form_save)) }
            },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.dashboard_delete_title, d.name)) },
            text = { Text(stringResource(R.string.dashboard_delete_body)) },
            confirmButton = { TextButton({ vm.deleteDashboard(d.meta.id); deleting = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Two small widgets share a row; medium and large ones take the full width. */
private fun widgetRows(list: List<WidgetUi>): List<List<WidgetUi>> {
    val rows = ArrayList<List<WidgetUi>>()
    var pending: WidgetUi? = null
    for (w in list) {
        if (w.widget.size == WidgetSize.S) {
            val p = pending
            if (p == null) pending = w else { rows += listOf(p, w); pending = null }
        } else {
            pending?.let { rows += listOf(it) }; pending = null
            rows += listOf(w)
        }
    }
    pending?.let { rows += listOf(it) }
    return rows
}

@Composable
private fun GoalsPanel(goals: List<GoalStatus>, editMode: Boolean, dashboardId: String?, actions: DashboardActions) {
    val c = Ops.colors
    // View mode shows goal progress only; adding goals (and the empty panel) belongs to edit mode.
    if (goals.isEmpty() && !editMode) return
    OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.dash_goals)) {
        if (goals.isEmpty()) Text(stringResource(R.string.dash_goals_empty), color = c.muted, fontSize = 12.sp)
        goals.forEach { s ->
            val g = s.goal
            val cur = s.current
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { actions.onEditGoal(g.meta.id) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(g.name, color = c.textStrong, fontSize = 14.sp)
                    val labels = LocalGoalLabels.current
                    val fmt = labels?.let { formatter(g.query.measures.first(), it) } ?: { v: Double? -> v?.let(::formatNumber) ?: "—" }
                    val target = fmt(g.target)
                    val period = stringResource(when (g.period) { Period.DAY -> R.string.period_day; Period.WEEK -> R.string.period_week; Period.MONTH -> R.string.period_month })
                    Text(
                        if (cur == null) stringResource(R.string.goal_not_started) else stringResource(R.string.goal_progress, fmt(cur.value), target, period),
                        color = if (cur?.met == true) c.green else c.muted, fontSize = 12.sp,
                    )
                    Text(stringResource(R.string.goal_streak, s.currentStreak, s.bestStreak), color = c.muted, fontSize = 11.sp)
                }
                GoalRingArc(goalFraction(g, cur?.value), if (cur?.met == true) c.green else c.blue, Modifier.size(width = 80.dp, height = 56.dp))
            }
        }
        if (editMode && dashboardId != null) OpsButton(stringResource(R.string.dash_add_goal), { actions.onAddGoal(dashboardId) }, Modifier.padding(top = 6.dp))
    }
}

/** Labels for goal rows, provided by the dashboard so the goal list can format durations and units. */
val LocalGoalLabels = androidx.compose.runtime.compositionLocalOf<Labels?> { null }

@Composable
private fun WidgetCard(w: WidgetUi, ui: DashboardUi, actions: DashboardActions, vm: DashboardViewModel, modifier: Modifier) {
    val c = Ops.colors
    val id = w.widget.meta.id
    var info by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ready = w.state as? WidgetState.Ready
    val exportSaved = stringResource(R.string.export_saved)
    val exportFailed = stringResource(R.string.export_failed)
    val dimTitles = ready?.table?.dimensions.orEmpty().associateWith { dimensionTitle(it, ui.labels) }
    val export = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val table = ready?.table
        if (uri != null && table != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { out ->
                    ResultTableCsv.write(table, out, { d, k -> keyLabel(d, k, ui.labels) }, { d -> dimTitles[d] ?: d })
                } ?: error("no stream")
            }.isSuccess
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                android.widget.Toast.makeText(context, if (ok) exportSaved else exportFailed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    val height: Dp = when (w.widget.size) { WidgetSize.S -> 70.dp; WidgetSize.M -> 110.dp; WidgetSize.L -> 190.dp }
    OpsPanel(modifier.then(if (!ui.editMode && (w.widget.vizType == VizType.KPI || w.widget.vizType == VizType.GAUGE)) Modifier.clickable { actions.onDrill(id, emptyList()) } else Modifier)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(w.widget.title, color = c.textStrong, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2)
            if (w.widget.vizType != VizType.GOAL_RING && w.query.sources.isNotEmpty()) {
                Box(Modifier.size(32.dp).clickable(role = Role.Button) { info = !info }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Info, stringResource(R.string.widget_query_info), tint = c.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (info) Text(QueryDescriber.describe(w.query, ui.labels.names()), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp))
        Box(Modifier.padding(top = 4.dp)) {
            when (val s = w.state) {
                WidgetState.Loading -> if (w.widget.vizType == VizType.GOAL_RING) GoalRingBody(w, ui) else Text(stringResource(R.string.widget_loading), color = c.muted, fontSize = 12.sp)
                WidgetState.Failed -> Text(stringResource(R.string.widget_failed), color = c.red, fontSize = 12.sp)
                WidgetState.Broken -> Column {
                    Text(stringResource(R.string.widget_source_changed), color = c.orange, fontSize = 12.sp)
                    OpsButton(stringResource(R.string.widget_fix), { actions.onEditWidget(id) }, Modifier.padding(top = 4.dp))
                }
                is WidgetState.Ready -> WidgetBody(w, s, ui.labels, height) { keys -> if (!ui.editMode) actions.onDrill(id, keys) }
            }
        }
        if (ui.editMode) {
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                EditButton(Icons.Default.KeyboardArrowUp, stringResource(R.string.widget_up)) { vm.move(id, -1) }
                EditButton(Icons.Default.KeyboardArrowDown, stringResource(R.string.widget_down)) { vm.move(id, 1) }
                Box(Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button, onClickLabel = stringResource(R.string.widget_size)) { vm.cycleSize(id) }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.widget_size_value, w.widget.size.name), color = c.link, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                }
                if (ready != null && w.widget.vizType != VizType.GOAL_RING) {
                    EditButton(Icons.Default.Share, stringResource(R.string.widget_export_csv)) { export.launch(w.widget.title.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-').ifEmpty { "widget" } + ".csv") }
                }
                EditButton(Icons.Default.Edit, stringResource(R.string.widget_edit)) { actions.onEditWidget(id) }
                EditButton(Icons.Default.Delete, stringResource(R.string.widget_remove)) { vm.delete(id) }
            }
        }
    }
}

@Composable
private fun EditButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Ops.colors.text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun GoalRingBody(w: WidgetUi, ui: DashboardUi) {
    val c = Ops.colors
    val goal = ui.goals.firstOrNull { it.goal.meta.id == w.appearance.goalId }
    if (goal == null) { Text(stringResource(R.string.widget_source_changed), color = c.orange, fontSize = 12.sp); return }
    val cur = goal.current
    Column {
        GoalRingArc(goalFraction(goal.goal, cur?.value), if (cur?.met == true) c.green else c.blue, Modifier.semantics { contentDescription = goal.goal.name })
        Text(stringResource(R.string.goal_streak, goal.currentStreak, goal.bestStreak), color = c.muted, fontSize = 11.sp)
    }
}

@Composable
fun WidgetBody(w: WidgetUi, s: WidgetState.Ready, labels: Labels, height: Dp, onKeys: (List<String>) -> Unit) {
    val c = Ops.colors
    val q = w.query
    val table = s.table
    val m = q.measures.first()
    val fmt = formatter(m, labels)
    val dim = table.dimensions.firstOrNull().orEmpty()
    // A result that was computed for another shape of query (while an editor recomputes) is never drawn.
    if (table.dimensions.size != q.groupBy.size || table.measures.size != q.measures.size) {
        Text(stringResource(R.string.widget_loading), color = c.muted, fontSize = 12.sp)
        return
    }
    val a = w.appearance
    Column {
        if (table.rows.isEmpty() && w.widget.vizType != VizType.KPI && w.widget.vizType != VizType.GAUGE) {
            Text(stringResource(R.string.widget_no_data), color = c.muted, fontSize = 12.sp)
        } else when (w.widget.vizType) {
            VizType.KPI -> {
                val v = firstValue(table, m)
                val level = a.levelOf(v)
                val levelText = level?.let { levelName(it) }
                Text(
                    (level?.let { it.glyph() + " " }.orEmpty()) + fmt(v), color = levelColor(level, c, c.green), fontSize = 30.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    modifier = if (levelText != null) Modifier.semantics { contentDescription = fmt(v) + ", " + levelText } else Modifier,
                )
                val prev = s.kpi?.previous
                if (v != null && prev != null && prev != 0.0) {
                    val pct = (v - prev) / Math.abs(prev) * 100
                    Text(
                        stringResource(R.string.widget_vs_previous, (if (pct >= 0) "▲ " else "▼ ") + Math.round(Math.abs(pct)) + "%"),
                        color = if (pct >= 0) c.green else c.red, fontSize = 11.sp,
                    )
                }
                s.kpi?.spark?.takeIf { it.size > 1 }?.let { Sparkline(it, levelColor(level, c, c.green), Modifier.fillMaxWidth().height(22.dp)) }
            }
            VizType.GAUGE -> {
                val v = firstValue(table, m)
                val level = a.levelOf(v)
                val lo = a.gaugeMin
                val hi = a.gaugeMax ?: niceMax(v ?: 0.0)
                val fraction = if (v == null || hi <= lo) 0f else ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
                OpsGauge(
                    fraction, fmt(v), fmt(lo), fmt(hi), levelColor(level, c, c.green),
                    stringResource(R.string.gauge_desc, w.widget.title, fmt(v), fmt(lo), fmt(hi)) + (level?.let { ", " + levelName(it) } ?: ""),
                    status = level?.glyph(),
                )
            }
            VizType.LINE -> {
                val prev = s.previous?.takeIf { a.compareLine && it.rows.isNotEmpty() }
                val n = table.rows.size
                val max = (table.rows.flatMap { it.values } + prev?.rows?.flatMap { it.values }.orEmpty()).filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
                val lastValue = table.rows.lastOrNull()?.values?.firstOrNull()
                val level = a.levelOf(lastValue)
                val series = q.measures.indices.map { i ->
                    val color = if (i == 0 && level != null) levelColor(level, c, c.palette[0]) else c.palette[i % c.palette.size]
                    val label = table.measures.getOrElse(i) { "" }
                    Series(table.rows.map { r -> r.values[i]?.let { (it / max).toFloat() } ?: Float.NaN }, color, if (i == 0 && level != null) level.glyph() + " " + label else label)
                } + listOfNotNull(prev?.let { p ->
                    // aligned by position: the previous window has the same length, so bucket i matches bucket i
                    Series(List(n) { i -> p.rows.getOrNull(i)?.values?.firstOrNull()?.let { (it / max).toFloat() } ?: Float.NaN }, c.muted, stringResource(R.string.series_previous), dashed = true)
                })
                val f = formatter(m, labels)
                OpsLineChart(
                    series, listOf(f(max), f(max / 2), f(0.0)), stringResource(R.string.chart_line_desc, w.widget.title, table.rows.size, f(max)) + (level?.let { ", " + levelName(it) } ?: ""),
                    height = height, target = a.target?.let { (it / max).toFloat() }, targetLabel = stringResource(R.string.series_target),
                    onPoint = { i -> table.rows.getOrNull(i)?.let { onKeys(it.keys) } },
                    actionLabels = table.rows.map { stringResource(R.string.chart_open_records, keyLabel(dim, it.keys.firstOrNull().orEmpty(), labels)) },
                )
            }
            VizType.BAR -> if (table.dimensions.size == 2) {
                val dim2 = table.dimensions[1]
                val xs = table.rows.map { it.keys[0] }.distinct()
                val stacks = table.rows.map { it.keys[1] }.distinct().sortedWith(KeyOrder)
                val byCell = table.rows.associate { (it.keys[0] to it.keys[1]) to (it.values[0]?.toFloat() ?: 0f) }
                OpsStackedBarChart(
                    xs.map { x -> stacks.map { st -> byCell[x to st] ?: 0f } }, xs.map { keyLabel(dim, it, labels) }, stacks.map { keyLabel(dim2, it, labels) },
                    stringResource(R.string.chart_stacked_desc, w.widget.title, xs.size, stacks.size), height = height,
                    onBar = { i -> xs.getOrNull(i)?.let { onKeys(listOf(it)) } },
                    actionLabels = xs.map { stringResource(R.string.chart_open_records, keyLabel(dim, it, labels)) },
                )
            } else {
                val levels = table.rows.map { a.levelOf(it.values[0]) }
                OpsBarChart(
                    table.rows.map { it.values[0]?.let { v -> v.toFloat() } }, table.rows.map { keyLabel(dim, it.keys.firstOrNull().orEmpty(), labels) }, c.green,
                    stringResource(R.string.chart_bar_desc, w.widget.title, table.rows.size), height = height,
                    maxLabel = stringResource(R.string.chart_max, fmt(table.rows.maxOf { it.values[0] ?: 0.0 })),
                    onBar = { i -> table.rows.getOrNull(i)?.let { onKeys(it.keys) } },
                    actionLabels = table.rows.map { stringResource(R.string.chart_open_records, keyLabel(dim, it.keys.firstOrNull().orEmpty(), labels)) },
                    barColors = if (levels.any { it != null }) levels.map { levelColor(it, c, c.green) } else null,
                )
                LevelSummary(levels)
            }
            VizType.PIE -> OpsPieChart(
                table.rows.map { Slice(keyLabel(dim, it.keys.firstOrNull().orEmpty(), labels), (it.values[0] ?: 0.0).toFloat(), fmt(it.values[0])) }, stringResource(R.string.widget_other),
                stringResource(R.string.chart_pie_desc, w.widget.title, table.rows.size),
                onSlice = { i -> table.rows.getOrNull(i)?.let { onKeys(it.keys) } }, donut = a.donut,
            )
            VizType.HEATMAP -> HeatmapBody(w, table, m, labels, onKeys)
            VizType.TABLE -> {
                val fs = q.measures.map { formatter(it, labels) }
                val header = table.dimensions.map { dimensionTitle(it, labels) } + table.measures
                val maxRows = if (w.widget.size == WidgetSize.L) 14 else 6
                OpsTable(
                    header, table.rows.map { r -> r.keys.mapIndexed { i, k -> keyLabel(table.dimensions.getOrElse(i) { "" }, k, labels) } + r.values.mapIndexed { i, v -> fs[i](v) } },
                    maxRows = maxRows, moreLabel = stringResource(R.string.widget_more_rows, (table.rows.size - maxRows).coerceAtLeast(0)),
                    onRow = { i -> table.rows.getOrNull(i)?.let { onKeys(it.keys) } },
                )
            }
            VizType.GOAL_RING -> Unit
        }
        val meta = table.meta
        if (meta.excludedInProgress > 0) Text(stringResource(R.string.widget_excluded_running, meta.excludedInProgress), color = c.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        if (meta.excludedMissingValues > 0) Text(stringResource(R.string.widget_excluded_missing, meta.excludedMissingValues), color = c.muted, fontSize = 10.sp)
    }
}

private fun levelColor(level: Level?, c: OpsColors, default: androidx.compose.ui.graphics.Color) = when (level) {
    null -> default
    Level.OK -> c.green
    Level.WARN -> c.yellow
    Level.BAD -> c.red
}

@Composable
private fun levelName(level: Level) = stringResource(when (level) { Level.OK -> R.string.level_ok; Level.WARN -> R.string.level_warn; Level.BAD -> R.string.level_bad })

/** "✓ 5  ! 2  ✗ 1": how many bars fall in each level, so bar colour is not the only cue. */
@Composable
private fun LevelSummary(levels: List<Level?>) {
    if (levels.all { it == null }) return
    val counts = Level.entries.map { l -> l to levels.count { it == l } }.filter { it.second > 0 }
    val text = counts.joinToString("   ") { (l, n) -> "${l.glyph()} $n" }
    val names = Level.entries.associateWith { levelName(it) }
    val description = counts.joinToString(", ") { (l, n) -> "$n ${names[l]}" }
    Text(text, color = Ops.colors.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp).semantics { contentDescription = description })
}

/** The smallest 1, 2 or 5 times a power of ten that is at least [v]: a steady-looking gauge scale when none is set. */
private fun niceMax(v: Double): Double {
    if (v <= 1.0) return 1.0
    var p = 1.0
    while (p * 10 < v) p *= 10
    return listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { it >= v }
}

@Composable
private fun HeatmapBody(w: WidgetUi, table: ResultTable, m: Measure, labels: Labels, onKeys: (List<String>) -> Unit) {
    val dimRow = table.dimensions[0]
    val dimCol = table.dimensions[1]
    // the latest rows and the first columns that fit: a 30-day by 24-hour grid is the largest one drawn
    val rowKeys = table.rows.map { it.keys[0] }.distinct().takeLast(31)
    // rows arrive sorted, but the columns of the first row may have gaps: sort them too
    val colKeys = table.rows.map { it.keys[1] }.distinct().sortedWith(KeyOrder).take(24)
    val byCell = table.rows.associate { (it.keys[0] to it.keys[1]) to it.values[0] }
    val max = byCell.values.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val fmt = formatter(m, labels)
    val rowLabels = rowKeys.map { keyLabel(dimRow, it, labels) }
    val colLabels = colKeys.map { keyLabel(dimCol, it, labels) }
    val peak = byCell.entries.filter { it.key.first in rowKeys && it.key.second in colKeys }.maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }
    val peakText = peak?.let { (k, v) -> stringResource(R.string.heatmap_peak, keyLabel(dimRow, k.first, labels) + " · " + keyLabel(dimCol, k.second, labels), fmt(v)) }.orEmpty()
    val cells = rowKeys.indices.flatMap { i -> colKeys.indices.mapNotNull { j ->
        byCell[rowKeys[i] to colKeys[j]]?.let { v -> (i to j) to stringResource(R.string.heatmap_cell, rowLabels[i], colLabels[j], fmt(v)) }
    } }
    Box(Modifier.horizontalScroll(rememberScrollState())) {
        OpsHeatmap(
            rowLabels, colLabels, rowKeys.map { r -> colKeys.map { cK -> byCell[r to cK]?.let { (it / max).toFloat() } } },
            fmt(0.0), fmt(max), peakText, stringResource(R.string.heatmap_desc, w.widget.title, rowKeys.size, colKeys.size),
            onCell = { i, j -> onKeys(listOf(rowKeys[i], colKeys[j])) }, cellLabels = cells,
        )
    }
}

/** Dashboard-wide filters: category, tag and type. They narrow every widget; goals keep their own queries. */
@Composable
private fun DashboardFilterDialog(ui: DashboardUi, onDismiss: () -> Unit, onChange: (DashboardFilters) -> Unit) {
    val c = Ops.colors
    val f = ui.filters
    fun <T> Set<T>.flip(x: T) = if (x in this) this - x else this + x
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.dash_done)) } },
        dismissButton = { if (!f.isEmpty) TextButton({ onChange(DashboardFilters()) }) { Text(stringResource(R.string.filter_clear)) } },
        title = { Text(stringResource(R.string.dash_filter_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.dash_filter_hint), color = c.muted, fontSize = 12.sp)
                if (ui.categories.isNotEmpty()) {
                    Text(stringResource(R.string.filter_categories), color = c.text, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ui.categories.forEach { k -> OpsFilterChip(k.meta.id in f.categories, { onChange(f.copy(categories = f.categories.flip(k.meta.id))) }, { Text(k.name) }) }
                    }
                }
                val types = ui.labels.definitions.values.filter { !it.archived }.sortedBy { it.name.lowercase() }
                if (types.isNotEmpty()) {
                    Text(stringResource(R.string.filter_types), color = c.text, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        types.forEach { t -> OpsFilterChip(t.meta.id in f.types, { onChange(f.copy(types = f.types.flip(t.meta.id))) }, { Text(t.name) }) }
                    }
                }
                if (ui.labels.tags.isNotEmpty()) {
                    Text(stringResource(R.string.filter_tags), color = c.text, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ui.labels.tags.forEach { (id, name) -> OpsFilterChip(id in f.tags, { onChange(f.copy(tags = f.tags.flip(id))) }, { Text(name) }) }
                    }
                }
            }
        },
    )
}

@Composable
private fun dimensionTitle(dim: String, labels: Labels): String = when {
    dim.startsWith("time:") -> stringResource(R.string.dim_time)
    dim == "hourOfDay" -> stringResource(R.string.dim_hour)
    dim == "weekday" -> stringResource(R.string.dim_weekday)
    dim == "tag" -> stringResource(R.string.dim_tag)
    dim == "eventType" -> stringResource(R.string.dim_type)
    dim.startsWith("option:") -> labels.fields[dim.removePrefix("option:")]?.name ?: ""
    dim.startsWith("range:") -> labels.fields[dim.removePrefix("range:")]?.name ?: ""
    else -> dim
}

/** Elapsed time of a running timer, ticking each second while the dashboard is on screen. */
@Composable
private fun liveElapsed(startAt: Long): String {
    val text by produceState(formatDuration((System.currentTimeMillis() - startAt) / 1000), startAt) {
        while (true) {
            value = formatDuration((System.currentTimeMillis() - startAt) / 1000)
            kotlinx.coroutines.delay(1_000)
        }
    }
    return text
}
