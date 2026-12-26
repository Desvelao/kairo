package app.event_scope.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.data.CaptureResult
import app.event_scope.core.data.CaptureService
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RunningTimer(val record: EventRecord, val name: String)

/** One-line confirmations with Undo (and Edit where it makes sense). */
data class CaptureToast(val kind: Kind, val name: String, val recordId: String, val canEdit: Boolean, val ids: List<String> = emptyList()) {
    enum class Kind { LOGGED, STARTED, STOPPED, DELETED, DELETED_MANY }
}

sealed interface CaptureEvent {
    data class Toast(val toast: CaptureToast) : CaptureEvent
    /** A timer of this type already runs: offer Stop or Start another. */
    data class AskSecond(val definition: EventDefinition, val running: List<EventRecord>) : CaptureEvent
    /** The type cannot be logged in one tap; open its form instead. */
    data class OpenForm(val definitionId: String) : CaptureEvent
    /** A timer was started: the UI may need to ask for the notification permission. */
    data object TimerStarted : CaptureEvent
}

/** Everything the Record button, the dashboard timers and the Events list share. */
@HiltViewModel
class CaptureViewModel @Inject constructor(
    private val capture: CaptureService,
    private val records: RecordRepository,
    definitions: DefinitionRepository,
) : ViewModel() {
    val types: StateFlow<List<EventDefinition>> = definitions.observeDefinitions(includeArchived = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val running: StateFlow<List<RunningTimer>> = combine(records.observeRunning(), definitions.observeDefinitions(true)) { r, d ->
        val names = d.associate { it.meta.id to it.name }
        r.map { RunningTimer(it, names[it.definitionId] ?: "") }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _events = MutableSharedFlow<CaptureEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<CaptureEvent> = _events

    fun quickLog(definitionId: String, allowSecond: Boolean = false) {
        viewModelScope.launch {
            when (val r = capture.quickLog(definitionId, allowSecond)) {
                is CaptureResult.Logged -> _events.emit(CaptureEvent.Toast(CaptureToast(CaptureToast.Kind.LOGGED, r.definition.name, r.record.meta.id, true)))
                is CaptureResult.Started -> {
                    _events.emit(CaptureEvent.Toast(CaptureToast(CaptureToast.Kind.STARTED, r.definition.name, r.record.meta.id, true)))
                    _events.emit(CaptureEvent.TimerStarted)
                }
                is CaptureResult.AlreadyRunning -> _events.emit(CaptureEvent.AskSecond(r.definition, r.running))
                is CaptureResult.NotQuickLoggable -> _events.emit(CaptureEvent.OpenForm(definitionId))
            }
        }
    }

    fun stop(recordId: String, name: String) {
        viewModelScope.launch {
            capture.stop(recordId)?.let { _events.emit(CaptureEvent.Toast(CaptureToast(CaptureToast.Kind.STOPPED, name, it.meta.id, false))) }
        }
    }

    fun delete(recordId: String, name: String) {
        viewModelScope.launch {
            records.delete(recordId)
            _events.emit(CaptureEvent.Toast(CaptureToast(CaptureToast.Kind.DELETED, name, recordId, false)))
        }
    }

    fun deleteMany(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { records.delete(it) }
            _events.emit(CaptureEvent.Toast(CaptureToast(CaptureToast.Kind.DELETED_MANY, ids.size.toString(), ids.first(), false, ids)))
        }
    }

    /** Undo of whatever the toast announced. */
    fun undo(toast: CaptureToast) {
        viewModelScope.launch {
            when (toast.kind) {
                CaptureToast.Kind.DELETED -> records.undelete(toast.recordId)
                CaptureToast.Kind.DELETED_MANY -> toast.ids.forEach { records.undelete(it) }
                else -> capture.undo(toast.recordId)
            }
        }
    }
}
