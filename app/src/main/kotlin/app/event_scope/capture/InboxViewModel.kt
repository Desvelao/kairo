package app.event_scope.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class InboxItem(val record: EventRecord, val name: String)

data class InboxGroup(val source: SourceKind, val items: List<InboxItem>)

/** Automatically captured records waiting for confirmation, grouped by where they came from. */
@HiltViewModel
class InboxViewModel @Inject constructor(
    private val ingest: IngestRepository,
    definitions: DefinitionRepository,
) : ViewModel() {
    val pendingCount: StateFlow<Int> = ingest.observePendingCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val groups: StateFlow<List<InboxGroup>> = combine(ingest.observePending(), definitions.observeDefinitions(true)) { pending, defs ->
        val names = defs.associate { it.meta.id to it.name }
        pending.groupBy { it.source }.map { (src, list) -> InboxGroup(src, list.map { InboxItem(it, names[it.definitionId].orEmpty()) }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun confirm(ids: List<String>) { viewModelScope.launch { ingest.confirm(ids) } }
    fun discard(ids: List<String>) { viewModelScope.launch { ingest.discard(ids) } }

    /** Confirms everything from this source and trusts it from now on. */
    fun trust(group: InboxGroup) {
        viewModelScope.launch {
            ingest.setTrusted(group.source, true)
            ingest.confirm(group.items.map { it.record.meta.id })
        }
    }
}
