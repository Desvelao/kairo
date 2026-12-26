package app.event_scope.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

data class EventRow(val record: EventRecord, val name: String, val isDuration: Boolean)

enum class RangeChoice(val days: Int?) { ANY(null), TODAY(1), DAYS_7(7), DAYS_30(30), DAYS_90(90) }

data class EventsState(
    val rows: List<EventRow> = emptyList(),
    val text: String = "",
    val types: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val range: RangeChoice = RangeChoice.ANY,
    val status: RecordStatus = RecordStatus.ALL,
    val sort: RecordSort = RecordSort.NEWEST,
    val selected: Set<String> = emptySet(),
    val definitions: List<EventDefinition> = emptyList(),
    val allTags: List<Tag> = emptyList(),
    val allCategories: List<Category> = emptyList(),
    val saved: List<SavedFilter> = emptyList(),
    val total: Int = 0,
    val loaded: Boolean = false,
    val endReached: Boolean = false,
) {
    val filtered get() = text.isNotBlank() || types.isNotEmpty() || tags.isNotEmpty() || categories.isNotEmpty() || range != RangeChoice.ANY || status != RecordStatus.ALL
}

/** The Events list: search, filters, sort, paging and multi-select, all answered by SQL one page at a time. */
@OptIn(FlowPreview::class)
@HiltViewModel
class EventsViewModel @Inject constructor(
    private val records: RecordRepository,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
    private val savedFilters: SavedFilterRepository,
    private val clock: Clock,
) : ViewModel() {
    private val _state = MutableStateFlow(EventsState())
    val state: StateFlow<EventsState> = _state.asStateFlow()
    private val reload = MutableStateFlow(0)
    private var names: Map<String, EventDefinition> = emptyMap()

    init {
        viewModelScope.launch { definitions.observeCategories().collect { c -> _state.update { it.copy(allCategories = c) } } }
        viewModelScope.launch { savedFilters.observeAll().collect { l -> _state.update { it.copy(saved = l) } } }
        viewModelScope.launch {
            // typing waits a moment; every other change reloads at once, and so does any change to a record
            // the query part of the state, with typing debounced so each keystroke does not hit the database
            val query = _state.map { it.copy(rows = emptyList(), selected = emptySet(), total = 0, loaded = false, endReached = false, definitions = emptyList(), allTags = emptyList(), allCategories = emptyList(), saved = emptyList()) }
                .distinctUntilChanged().debounce { if (it.text != lastText) 250L else 0L }
            combine(query, records.observeLastChange(), reload, definitions.observeDefinitions(true), tagRepo.observeTags()) { s, _, _, d, t -> Triple(s, d, t) }
                .collectLatest { (s, d, t) ->
                    lastText = s.text
                    names = d.associateBy { it.meta.id }
                    val q = queryOf(s)
                    val keep = maxOf(_state.value.rows.size, PAGE) // keep the pages already loaded when a record changes
                    val page = records.page(q, keep, 0)
                    _state.update { it.copy(rows = page.map(::row), definitions = d.filter { x -> !x.archived }, allTags = t, total = 0, loaded = true, endReached = page.size < keep) }
                    val total = records.countMatching(q)
                    _state.update { it.copy(total = total, selected = it.selected.filter { id -> page.any { r -> r.meta.id == id } }.toSet()) }
                }
        }
    }

    private var lastText = ""

    private fun row(r: EventRecord) = EventRow(r, names[r.definitionId]?.name.orEmpty(), names[r.definitionId]?.mode == EventMode.DURATION)

    private fun queryOf(s: EventsState): RecordQuery {
        val zone = ZoneId.systemDefault()
        val from = s.range.days?.let { days ->
            Instant.ofEpochMilli(clock.nowMillis()).atZone(zone).toLocalDate().minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return RecordQuery(s.text, s.types, s.tags, from, null, s.status, s.sort, s.categories)
    }

    fun update(change: (EventsState) -> EventsState) = _state.update { change(it).copy(rows = it.rows.take(PAGE)) }

    /** Loads the next page when the list nears its end. */
    fun loadMore() {
        val s = _state.value
        if (s.endReached || !s.loaded) return
        viewModelScope.launch {
            val page = records.page(queryOf(s), PAGE, s.rows.size)
            _state.update { st -> if (st.rows.size != s.rows.size) st else st.copy(rows = st.rows + page.map(::row), endReached = page.size < PAGE) }
        }
    }

    /** Stores the current filters under [name]. */
    fun saveSearch(name: String) {
        val s = _state.value
        val search = SavedSearch(s.text, s.types, s.tags, s.categories, s.range.days, s.status, s.sort)
        viewModelScope.launch { savedFilters.save(name, search.toJson()) }
    }

    fun applySearch(f: SavedFilter) {
        val x = SavedSearch.fromJson(f.filterJson)
        update { it.copy(text = x.text, types = x.types, tags = x.tags, categories = x.categories, range = RangeChoice.entries.firstOrNull { r -> r.days == x.rangeDays } ?: RangeChoice.ANY, status = x.status, sort = x.sort) }
    }

    fun deleteSearch(id: String) { viewModelScope.launch { savedFilters.delete(id) } }

    fun toggle(id: String) = _state.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }
    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    companion object { const val PAGE = 50 }
}
