package app.event_scope.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TypeKeys(val definition: EventDefinition, val fieldKeys: List<Pair<String, FieldType>>)

data class IntegrationsState(val callers: List<ApiCaller> = emptyList(), val trusted: Boolean = false, val paused: Boolean = false, val types: List<TypeKeys> = emptyList())

@HiltViewModel
class IngestLogViewModel @Inject constructor(private val ingest: IngestRepository) : ViewModel() {
    val entries: StateFlow<List<IngestLogEntry>?> = ingest.observeLog().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun clear() { viewModelScope.launch { ingest.clearLog() } }
}

@HiltViewModel
class IntegrationsViewModel @Inject constructor(
    private val ingest: IngestRepository,
    private val definitions: DefinitionRepository,
) : ViewModel() {
    private val keys = MutableStateFlow<List<TypeKeys>>(emptyList())

    init {
        viewModelScope.launch {
            keys.value = definitions.observeDefinitions(false).first().map { d ->
                TypeKeys(d, definitions.getFields(d.meta.id).map { it.key to it.type })
            }
        }
    }

    val state: StateFlow<IntegrationsState> = combine(ingest.observeCallers(), ingest.observeSources(), keys) { callers, sources, k ->
        val s = sources.firstOrNull { it.type == SourceKind.INTENT_API }
        IntegrationsState(callers.filter { it.active }, s?.trusted == true, s?.paused == true, k)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), IntegrationsState())

    fun revoke(pkg: String) { viewModelScope.launch { ingest.revoke(pkg) } }
    fun setTrusted(v: Boolean) { viewModelScope.launch { ingest.setTrusted(SourceKind.INTENT_API, v) } }
    fun setPaused(v: Boolean) { viewModelScope.launch { ingest.setPaused(SourceKind.INTENT_API, v) } }
}
