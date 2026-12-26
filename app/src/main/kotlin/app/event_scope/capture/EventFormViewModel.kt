package app.event_scope.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

/** What the user typed for one field; which members matter depends on the field type. */
data class Input(
    val text: String = "",
    val options: Set<String> = emptySet(),
    val bool: Boolean? = null,
    val rating: Int? = null,
)

data class FieldUi(val field: FieldDefinition, val options: List<FieldOption>)

data class FormState(
    val loading: Boolean = true,
    val definition: EventDefinition? = null,
    val fields: List<FieldUi> = emptyList(),
    val inputs: Map<String, Input> = emptyMap(),
    val startAt: Long = 0,
    val endAt: Long? = null,
    /** DURATION, new record: start a timer instead of logging a finished event. */
    val timerMode: Boolean = true,
    val notes: String = "",
    val tags: String = "",
    /** Error code per field ID; the null key holds form-level errors (such as end before start). */
    val errors: Map<String?, String> = emptyMap(),
    val editing: Boolean = false,
    val saved: Boolean = false,
    val startedTimer: Boolean = false,
)

/**
 * The form is generated from the event type: fields in display order, notes, tags, and timestamps or a timer.
 * It edits a new record (route arg `definitionId`) or an existing one (`recordId`). Validation is the same
 * [DefinitionRules] used by every other way in, shown inline.
 */
@HiltViewModel
class EventFormViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
    private val tags: TagRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
) : ViewModel() {
    private val definitionId: String? = savedState["definitionId"]
    private val recordId: String? = savedState["recordId"]
    /** New record pre-filled from this one (Duplicate). */
    private val duplicateId: String? = savedState["duplicateId"]
    private val _state = MutableStateFlow(FormState())
    val state: StateFlow<FormState> = _state.asStateFlow()
    private var existing: EventRecord? = null

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        existing = recordId?.let { records.getRecord(it) }
        val template = duplicateId?.let { records.getRecord(it) }
        val defId = existing?.definitionId ?: template?.definitionId ?: definitionId ?: return
        val def = definitions.getDefinition(defId) ?: return
        val fields = definitions.getFields(defId).map { FieldUi(it, definitions.getOptions(it.meta.id)) }
        val now = clock.nowMillis()
        val inputs = fields.associate { ui -> ui.field.meta.id to inputFor(ui.field, existing ?: template) }
        val e = existing
        val length = template?.endAt?.let { it - template.startAt }
        _state.value = FormState(
            loading = false, definition = def, fields = fields, inputs = inputs,
            startAt = e?.startAt ?: now, endAt = e?.endAt ?: length?.let { now + it },
            // a duplicate of a finished duration starts as a past event of the same length; otherwise a duration starts a timer
            timerMode = e == null && def.mode == EventMode.DURATION && length == null,
            notes = (e ?: template)?.notes.orEmpty(), tags = (e ?: template)?.let { tags.namesFor(it.tagIds).joinToString(", ") }.orEmpty(), editing = e != null,
        )
    }

    private fun inputFor(f: FieldDefinition, record: EventRecord?): Input {
        val values = if (record != null) record.values.filter { it.fieldId == f.meta.id } else FieldDefaults.parse(f)
        val first = values.firstOrNull() ?: return Input()
        return when (f.type) {
            FieldType.TEXT -> Input(text = first.text.orEmpty())
            FieldType.NUMBER -> Input(text = first.num?.let(::fmt).orEmpty())
            FieldType.DURATION -> Input(text = first.num?.let { fmt(it / 60.0) }.orEmpty()) // typed in minutes
            FieldType.RATING -> Input(rating = first.num?.toInt())
            FieldType.BOOLEAN -> Input(bool = first.bool)
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> Input(options = values.mapNotNull { it.optionId }.toSet())
        }
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

    fun setInput(fieldId: String, input: Input) = _state.update { it.copy(inputs = it.inputs + (fieldId to input), errors = it.errors - fieldId) }
    fun setStart(ms: Long) = _state.update { it.copy(startAt = ms, errors = it.errors - null) }
    fun setEnd(ms: Long?) = _state.update { it.copy(endAt = ms, errors = it.errors - null) }
    fun setTimerMode(on: Boolean) = _state.update { it.copy(timerMode = on, endAt = if (on) null else (it.endAt ?: it.startAt)) }
    fun setNotes(v: String) = _state.update { it.copy(notes = v) }
    fun setTags(v: String) = _state.update { it.copy(tags = v) }

    fun save() {
        val s = _state.value
        val def = s.definition ?: return
        viewModelScope.launch {
            val errors = HashMap<String?, String>()
            val values = ArrayList<FieldValue>()
            for (ui in s.fields) {
                val f = ui.field
                if (f.archived) { existing?.values?.filter { it.fieldId == f.meta.id }?.let(values::addAll); continue }
                val input = s.inputs[f.meta.id] ?: Input()
                when (f.type) {
                    FieldType.TEXT -> if (input.text.isNotBlank()) values += FieldValue(f.meta.id, text = input.text.trim())
                    FieldType.NUMBER, FieldType.DURATION -> if (input.text.isNotBlank()) {
                        val n = input.text.trim().replace(',', '.').toDoubleOrNull()
                        if (n == null) errors[f.meta.id] = "bad_value"
                        else values += FieldValue(f.meta.id, num = if (f.type == FieldType.DURATION) n * 60.0 else n)
                    }
                    FieldType.RATING -> input.rating?.let { values += FieldValue(f.meta.id, num = it.toDouble()) }
                    FieldType.BOOLEAN -> input.bool?.let { values += FieldValue(f.meta.id, bool = it) }
                    FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> input.options.forEach { values += FieldValue(f.meta.id, optionId = it) }
                }
            }
            if (errors.isNotEmpty()) { _state.update { it.copy(errors = errors) }; return@launch }
            val end = if (def.mode == EventMode.DURATION && !s.timerMode) s.endAt else if (def.mode == EventMode.DURATION && s.editing) s.endAt else null
            val now = clock.nowMillis()
            val e = existing
            val record = EventRecord(
                meta = e?.meta ?: SyncMeta(ids.newId(), now, now, null, device.value),
                definitionId = def.meta.id, startAt = s.startAt, endAt = end,
                startZone = e?.startZone ?: ZoneId.systemDefault().id, endZone = if (end != null) (e?.endZone ?: ZoneId.systemDefault().id) else null,
                notes = s.notes.trim(), source = e?.source ?: SourceKind.FORM, externalId = e?.externalId,
                reviewState = e?.reviewState ?: ReviewState.CONFIRMED, userEdited = e != null || false,
                values = values, tagIds = tags.idsForNames(s.tags.split(',')),
            )
            try {
                records.save(record)
                _state.update { it.copy(saved = true, startedTimer = end == null && def.mode == EventMode.DURATION && e == null) }
            } catch (ex: ValidationException) {
                _state.update { st -> st.copy(errors = ex.errors.associate { it.fieldId to it.code }) }
            }
        }
    }
}
