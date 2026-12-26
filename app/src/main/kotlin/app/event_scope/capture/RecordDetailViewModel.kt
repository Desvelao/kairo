package app.event_scope.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One field's value as the user reads it. */
data class DetailValue(val field: FieldDefinition, val text: String)

data class DetailState(
    val loading: Boolean = true,
    val record: EventRecord? = null,
    val definition: EventDefinition? = null,
    val values: List<DetailValue> = emptyList(),
    val tags: List<String> = emptyList(),
)

@HiltViewModel
class RecordDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val records: RecordRepository,
    private val definitions: DefinitionRepository,
    private val tagRepo: TagRepository,
) : ViewModel() {
    private val recordId: String = savedState["recordId"] ?: ""
    private val _state = MutableStateFlow(DetailState())
    val state: StateFlow<DetailState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            records.observeLastChange().collectLatest {
                val r = records.getRecord(recordId)
                val def = r?.let { definitions.getDefinition(it.definitionId) }
                if (r == null || def == null) { _state.value = DetailState(loading = false); return@collectLatest }
                val fields = definitions.getFields(def.meta.id, includeArchived = true)
                val options = fields.flatMap { definitions.getOptions(it.meta.id) }.associate { it.meta.id to it.label }
                val values = fields.mapNotNull { f ->
                    val vs = r.values.filter { it.fieldId == f.meta.id }
                    if (vs.isEmpty()) null else DetailValue(f, vs.joinToString(", ") { v -> render(f, v, options) })
                }
                _state.value = DetailState(false, r, def, values, tagRepo.namesFor(r.tagIds))
            }
        }
    }

    private fun render(f: FieldDefinition, v: FieldValue, options: Map<String, String>): String {
        fun num(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
        return when (f.type) {
            FieldType.TEXT -> v.text.orEmpty()
            FieldType.NUMBER -> num(v.num ?: 0.0) + (f.config.unit?.let { " $it" } ?: "")
            FieldType.RATING -> num(v.num ?: 0.0) + "/" + (f.config.scale ?: 5)
            FieldType.DURATION -> app.event_scope.ui.formatDuration(((v.num ?: 0.0)).toLong())
            FieldType.BOOLEAN -> if (v.bool == true) (f.config.trueLabel ?: "✓") else (f.config.falseLabel ?: "✗")
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> options[v.optionId] ?: v.optionId.orEmpty()
        }
    }
}
