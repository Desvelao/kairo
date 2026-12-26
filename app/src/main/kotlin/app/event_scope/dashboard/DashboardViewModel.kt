package app.event_scope.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.analytics.AnalyticsEngine
import app.event_scope.core.analytics.GoalEvaluator
import app.event_scope.core.analytics.GoalStatus
import app.event_scope.core.model.*
import app.event_scope.notify.CaptureSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

data class DashboardUi(
    val loaded: Boolean = false,
    val widgets: List<WidgetUi> = emptyList(),
    val goals: List<GoalStatus> = emptyList(),
    val labels: Labels = Labels(),
    val editMode: Boolean = false,
    val range: DateRange = DateRange.RelativeSpan(30, SpanUnit.DAYS),
    val presets: List<DateRange.RelativeSpan> = emptyList(),
    /** Every dashboard, the default first. */
    val dashboards: List<Dashboard> = emptyList(),
    /** The dashboard being shown; null until loaded. */
    val current: Dashboard? = null,
    /** Dashboard-wide filters of [current]. */
    val filters: DashboardFilters = DashboardFilters(),
    val categories: List<Category> = emptyList(),
)

/**
 * Widgets never run SQL: each one is a query run through the engine, results appear progressively, and they are
 * recomputed when the records of any source type change, when the range changes, or on refresh.
 */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val dashboards: DashboardRepository,
    private val goalsRepo: GoalRepository,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
    private val records: RecordRepository,
    private val engine: AnalyticsEngine,
    private val evaluator: GoalEvaluator,
    private val settings: CaptureSettings,
    private val clock: Clock,
) : ViewModel() {
    private val range = settings.rangeFlow
    private val editMode = MutableStateFlow(false)
    private val refreshTick = MutableStateFlow(0)
    private val states = MutableStateFlow<Map<String, WidgetState>>(emptyMap())
    private val goalStates = MutableStateFlow<List<GoalStatus>>(emptyList())
    private val categories = definitions.observeCategories().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val labels: StateFlow<Labels> = combine(definitions.observeDefinitions(true), tagRepo.observeTags()) { defs, tags ->
        val fields = defs.flatMap { definitions.getFields(it.meta.id, includeArchived = true) }
        Labels(
            defs.associateBy { it.meta.id }, fields.associateBy { it.meta.id },
            fields.flatMap { definitions.getOptions(it.meta.id) }.associate { it.meta.id to it.label },
            tags.associate { it.meta.id to it.name },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Labels())

    /** The dashboard the user picked this session; null follows the default one. */
    private val selectedId = MutableStateFlow<String?>(null)
    private val allDashboards = dashboards.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val dashboard = selectedId.flatMapLatest { id ->
        // A deleted (or unknown) selection falls back to the default dashboard.
        if (id == null) dashboards.observeDefault() else dashboards.observe(id).flatMapLatest { it?.let { d -> flowOf(d) } ?: dashboards.observeDefault() }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val ui: StateFlow<DashboardUi> = combine(dashboard, states, goalStates, labels, combine(combine(range, editMode, allDashboards) { d, e, all -> Triple(d, e, all) }, settings.presetsFlow, categories) { t, p, c -> Triple(t, p, c) }) { d, st, goals, l, (view, presets, cats) ->
        val (rangeValue, edit, all) = view
        val filters = DashboardFilters.fromJson(d?.dashboard?.filtersJson.orEmpty())
        val widgets = d?.widgets.orEmpty().map { w ->
            val a = Appearance.fromJson(w.appearanceJson)
            WidgetUi(w, a, st[w.meta.id] ?: WidgetState.Loading, effectiveQuery(w, a, rangeValue, filters))
        }
        DashboardUi(d != null, widgets, goals, l, edit, rangeValue, presets, all, d?.dashboard, filters, cats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUi())

    init {
        viewModelScope.launch { dashboards.ensureDefault() }
        viewModelScope.launch {
            // Recompute when widgets, the range, the labels (a deleted type) or any record change.
            combine(dashboard, range, labels, records.observeLastChange(), refreshTick) { d, n, l, _, _ -> Triple(d, n, l) }
                .collectLatest { (d, n, l) ->
                    val list = d?.widgets.orEmpty()
                    val filters = DashboardFilters.fromJson(d?.dashboard?.filtersJson.orEmpty())
                    states.update { old -> old.filterKeys { k -> list.any { it.meta.id == k } } }
                    coroutineScope { list.forEach { w -> launch { states.update { it + (w.meta.id to compute(w, n, l, filters)) } } } }
                }
        }
        viewModelScope.launch {
            // Goals belong to one dashboard: only the selected one's are shown.
            combine(goalsRepo.observeAll(), dashboard, allDashboards, records.observeLastChange(), refreshTick) { g, d, all, _, _ ->
                val current = d?.dashboard
                if (current == null) emptyList() else g.filter { it.belongsTo(current, all) }
            }.collectLatest { list ->
                goalStates.value = list.filter { it.active }.map { runCatching { evaluator.evaluate(it) }.getOrNull() }.filterNotNull()
            }
        }
    }

    private suspend fun compute(w: Widget, n: DateRange, l: Labels, filters: DashboardFilters): WidgetState {
        val a = Appearance.fromJson(w.appearanceJson)
        if (w.vizType == VizType.GOAL_RING) return WidgetState.Loading // drawn from the goals list
        val q = effectiveQuery(w, a, n, filters)
        if (isBroken(q, l)) return WidgetState.Broken
        return try {
            val table = engine.run(q)
            val kpi = if (w.vizType == VizType.KPI) kpiExtra(q, a, table) else null
            val previous = if (w.vizType == VizType.LINE && a.compareLine) previousWindow(q, clock.nowMillis(), ZoneId.systemDefault())?.let { engine.run(q.copy(range = it)) } else null
            WidgetState.Ready(table, kpi, previous)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetState.Failed
        }
    }

    private suspend fun kpiExtra(q: AnalyticsQuery, a: Appearance, current: ResultTable): KpiExtra {
        val zone = ZoneId.systemDefault()
        val (start, end) = q.range.resolve(clock.nowMillis(), zone)
        if (start == null || end == null) return KpiExtra(null, emptyList())
        val from: Long = start
        val to: Long = end
        val m = q.measures.first()
        val previous = if (a.compare) firstValue(engine.run(q.copy(range = DateRange.Absolute(from - (to - from), from))), m) else null
        val bucket = if ((to - from) > 120L * 86_400_000) TimeBucket.WEEK else TimeBucket.DAY
        val spark = if (a.sparkline) engine.run(q.copy(groupBy = listOf(Dimension.Time(bucket)))).rows.mapNotNull { it.values.first()?.toFloat() } else emptyList()
        return KpiExtra(previous, spark)
    }

    fun setFilters(f: DashboardFilters) { ui.value.current?.let { d -> viewModelScope.launch { dashboards.setFilters(d.meta.id, f) } } }
    fun setRange(r: DateRange) { settings.dashboardRange = r }
    fun select(id: String) { selectedId.value = id }
    fun createDashboard(name: String) { viewModelScope.launch { selectedId.value = dashboards.create(name).meta.id } }
    fun renameDashboard(id: String, name: String) { viewModelScope.launch { dashboards.rename(id, name) } }
    fun makeDefault(id: String) { viewModelScope.launch { dashboards.setDefault(id) } }
    fun deleteDashboard(id: String) { viewModelScope.launch { dashboards.delete(id) } }
    fun toggleEdit() { editMode.update { !it } }
    fun refresh() { refreshTick.update { it + 1 } }

    fun move(id: String, delta: Int) {
        val ids = ui.value.widgets.map { it.widget.meta.id }.toMutableList()
        val i = ids.indexOf(id)
        val j = i + delta
        if (i < 0 || j !in ids.indices) return
        ids[i] = ids[j].also { ids[j] = ids[i] }
        viewModelScope.launch { dashboards.setOrder(ids) }
    }

    fun cycleSize(id: String) {
        val w = ui.value.widgets.firstOrNull { it.widget.meta.id == id }?.widget ?: return
        val next = WidgetSize.entries[(w.size.ordinal + 1) % WidgetSize.entries.size]
        viewModelScope.launch { dashboards.saveWidget(w.copy(size = next)) }
    }

    fun delete(id: String) { viewModelScope.launch { dashboards.deleteWidget(id) } }
}
