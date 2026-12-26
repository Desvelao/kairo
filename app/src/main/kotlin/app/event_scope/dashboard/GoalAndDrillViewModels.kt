package app.event_scope.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.analytics.DrillDown
import app.event_scope.core.model.*
import app.event_scope.notify.CaptureSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class GoalEditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val types: List<EventDefinition> = emptyList(),
    val typeId: String? = null,
    val fields: List<FieldDefinition> = emptyList(),
    val measure: MeasureChoice = MeasureChoice(MeasureChoice.Kind.RECORDS),
    val name: String = "",
    val period: Period = Period.WEEK,
    val comparator: Comparator = Comparator.AT_LEAST,
    /** As typed. Duration measures are typed in hours and stored in seconds. */
    val target: String = "",
    val start: LocalDate = LocalDate.now(),
    val labels: Labels = Labels(),
    val error: String? = null,
    val saved: Boolean = false,
)

@HiltViewModel
class GoalEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
    private val goals: GoalRepository,
    private val dashboards: DashboardRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
) : ViewModel() {
    private val goalId: String? = savedState["goalId"]
    private val targetDashboardId: String? = savedState["dashboardId"]
    private val _state = MutableStateFlow(GoalEditorState())
    val state: StateFlow<GoalEditorState> = _state.asStateFlow()
    private var original: Goal? = null

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        val types = definitions.observeDefinitions(false).first()
        val labels = loadLabels(definitions, definitions.observeDefinitions(true).first(), tagRepo.observeTags().first())
        val g = goalId?.let { goals.get(it) }
        original = g
        var s = GoalEditorState(loading = false, isNew = g == null, types = types, labels = labels, typeId = types.singleOrNull()?.meta?.id)
        if (g != null) {
            val m = g.query.measures.first()
            val secs = measureIsSeconds(m, labels)
            s = s.copy(
                typeId = g.query.sources.firstOrNull(), measure = MeasureChoice.of(m), name = g.name, period = g.period, comparator = g.comparator,
                target = formatNumber(if (secs) g.target / 3600 else g.target), start = runCatching { LocalDate.parse(g.startDate) }.getOrDefault(LocalDate.now()),
            )
        }
        _state.value = withFields(s)
    }

    private suspend fun withFields(s: GoalEditorState): GoalEditorState =
        s.copy(fields = s.typeId?.let { definitions.getFields(it, includeArchived = false) }.orEmpty())

    fun change(block: (GoalEditorState) -> GoalEditorState) {
        viewModelScope.launch { _state.value = withFields(block(_state.value).copy(error = null)) }
    }

    fun isSeconds(s: GoalEditorState) = measureIsSeconds(s.measure.toMeasure(), s.labels)

    fun save(autoName: String) {
        val s = _state.value
        val type = s.typeId ?: run { _state.update { it.copy(error = "type") }; return }
        val typed = s.target.replace(',', '.').toDoubleOrNull() ?: run { _state.update { it.copy(error = "target") }; return }
        val now = clock.nowMillis()
        val old = original
        viewModelScope.launch {
        val goal = Goal(
            old?.meta ?: SyncMeta(ids.newId(), now, now, null, device.value), s.name.ifBlank { autoName },
            AnalyticsQuery(sources = listOf(type), range = DateRange.All, measures = listOf(s.measure.toMeasure())),
            s.period, s.comparator, if (isSeconds(s)) typed * 3600 else typed, s.start.toString(),
            old?.dashboardId?.takeIf { it.isNotBlank() } ?: targetDashboardId ?: dashboards.ensureDefault().meta.id, old?.active ?: true,
        )
        goals.save(goal); _state.update { it.copy(saved = true) }
        }
    }

    fun delete() { goalId?.let { id -> viewModelScope.launch { goals.delete(id); _state.update { it.copy(saved = true) } } } }
}

data class DrillRow(val record: EventRecord, val name: String, val isDuration: Boolean)

data class DrillState(val title: String = "", val rows: List<DrillRow> = emptyList(), val loading: Boolean = true, val truncated: Boolean = false)

/** Records behind one bar, point, slice or row; they refresh after an edit, so the widget and this list agree. */
@HiltViewModel
class DrillViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val dashboards: DashboardRepository,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
    private val records: RecordRepository,
    private val drill: DrillDown,
    private val settings: CaptureSettings,
) : ViewModel() {
    private val widgetId: String = savedState["widgetId"] ?: ""
    private val keys: List<String> = (savedState.get<String>("keys") ?: "").let { if (it.isEmpty()) emptyList() else it.split(SEP) }
    private val _state = MutableStateFlow(DrillState())
    val state: StateFlow<DrillState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            records.observeLastChange().collectLatest { load() }
        }
    }

    private suspend fun load() {
        val w = dashboards.getWidget(widgetId) ?: run { _state.value = DrillState(loading = false); return }
        val filters = DashboardFilters.fromJson(dashboards.observe(w.dashboardId).first()?.dashboard?.filtersJson.orEmpty())
        val query = effectiveQuery(w, Appearance.fromJson(w.appearanceJson), settings.dashboardRange, filters)
        val defs = definitions.observeDefinitions(true).first()
        val labels = loadLabels(definitions, defs, tagRepo.observeTags().first())
        val ids = drill.recordsFor(query, keys)
        val rows = ids.take(LIMIT).mapNotNull { records.getRecord(it) }.sortedByDescending { it.startAt }
            .map { DrillRow(it, labels.definitions[it.definitionId]?.name.orEmpty(), labels.definitions[it.definitionId]?.mode == EventMode.DURATION) }
        val title = keys.mapIndexed { i, k -> keyLabel(dimensionName(query.groupBy.getOrNull(i)), k, labels) }.joinToString(" · ").ifEmpty { w.title }
        _state.value = DrillState(title, rows, false, ids.size > LIMIT)
    }

    private fun dimensionName(d: Dimension?) = when (d) {
        is Dimension.Time -> "time:${d.bucket.name.lowercase()}"
        Dimension.HourOfDay -> "hourOfDay"
        Dimension.Weekday -> "weekday"
        is Dimension.SelectOption -> "option:${d.fieldId}"
        Dimension.Tag -> "tag"
        Dimension.EventType -> "eventType"
        is Dimension.NumericRange -> "range:${d.fieldId}"
        null -> ""
    }

    companion object {
        const val SEP = "\u001f"
        const val LIMIT = 200
    }
}
