package app.event_scope.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.*
import app.event_scope.dashboard.addSuggestions
import app.event_scope.notify.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DefinitionsViewModel @Inject constructor(
    private val definitions: DefinitionRepository,
    private val installer: TemplateInstaller,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
) : ViewModel() {
    val categories: StateFlow<List<Category>> = definitions.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Adds a category, or renames [existing]. Blank names are ignored. */
    fun saveCategory(existing: Category?, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val now = clock.nowMillis()
            val c = existing?.copy(name = name.trim())
                ?: Category(SyncMeta(ids.newId(), now, now, null, device.value), name.trim(), 0, "", categories.value.size)
            definitions.saveCategory(c)
        }
    }

    /**
     * Soft-deletes the category. Event types keep their (now dangling) id and show as uncategorized, so nothing
     * about them or their records changes.
     */
    fun deleteCategory(category: Category) {
        viewModelScope.launch { definitions.saveCategory(category.copy(meta = category.meta.copy(deletedAt = clock.nowMillis()))) }
    }

    val all: StateFlow<List<EventDefinition>?> = definitions.observeDefinitions(includeArchived = true)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val templates: List<Template> by lazy { installer.available() }

    fun install(selected: List<Template>) { viewModelScope.launch { installer.install(selected) } }
}

data class OptionEdit(val id: String, val label: String, val archived: Boolean = false)

data class FieldEdit(
    val id: String,
    val name: String,
    val type: FieldType,
    val required: Boolean = false,
    val scale: Int = 5,
    val unit: String = "",
    /** Default as typed: a number or text; for BOOLEAN [defaultBool]; for selects [defaultOptions]. */
    val defaultText: String = "",
    val defaultBool: Boolean? = null,
    val defaultOptions: Set<String> = emptySet(),
    val options: List<OptionEdit> = emptyList(),
    val archived: Boolean = false,
    val isNew: Boolean = true,
)

data class ReminderEdit(
    val enabled: Boolean = false,
    val kind: ReminderSchedule.Kind = ReminderSchedule.Kind.AT_TIME,
    val hour: Int = 9,
    val minute: Int = 0,
    val weekdays: Set<Int> = emptySet(),
    val existingId: String? = null,
)

data class EditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val name: String = "",
    val description: String = "",
    val mode: EventMode = EventMode.POINT,
    val categoryId: String? = null,
    val quickLog: Boolean = false,
    val archived: Boolean = false,
    val fields: List<FieldEdit> = emptyList(),
    val reminder: ReminderEdit = ReminderEdit(),
    val errors: List<String> = emptyList(),
    val recordCount: Int = 0,
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val needsNotificationPermission: Boolean = false,
    /** Stable key of an existing type, used in links and NFC tags. */
    val key: String = "",
    /** Ready-made widgets offered once a new type is saved: title and suggestion. */
    val suggestions: List<Pair<String, SuggestedWidgets.Suggestion>> = emptyList(),
)

@HiltViewModel
class DefinitionEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
    private val reminders: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
    private val dashboards: DashboardRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {
    private val definitionId: String? = savedState["definitionId"]
    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()
    val categories: StateFlow<List<Category>> = definitions.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var original: EventDefinition? = null
    private val originalFields = HashMap<String, FieldDefinition>()
    private val originalOptions = HashMap<String, FieldOption>()

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        val id = definitionId
        if (id == null) { _state.value = EditorState(loading = false); return }
        val def = definitions.getDefinition(id) ?: run { _state.value = EditorState(loading = false, deleted = true); return }
        original = def
        val fields = definitions.getFields(id, includeArchived = true)
        val edits = fields.map { f ->
            originalFields[f.meta.id] = f
            val opts = definitions.getOptions(f.meta.id)
            opts.forEach { originalOptions[it.meta.id] = it }
            val dv = FieldDefaults.parse(f)
            FieldEdit(
                id = f.meta.id, name = f.name, type = f.type, required = f.required, scale = f.config.scale ?: 5, unit = f.config.unit.orEmpty(),
                defaultText = dv.firstOrNull()?.let { v -> v.num?.let(::fmt) ?: v.text }.orEmpty(), defaultBool = dv.firstOrNull()?.bool,
                defaultOptions = dv.mapNotNull { it.optionId }.toSet(), options = opts.map { OptionEdit(it.meta.id, it.label, it.archived) },
                archived = f.archived, isNew = false,
            )
        }
        val rem = reminders.forDefinition(id)?.let { r -> ReminderSchedule.fromJson(r.scheduleJson)?.let { s -> ReminderEdit(r.active, s.kind, s.hour, s.minute, s.weekdays, r.meta.id) } }
        _state.value = EditorState(
            loading = false, isNew = false, name = def.name, description = def.description, mode = def.mode, categoryId = def.categoryId, quickLog = def.quickLog,
            archived = def.archived, fields = edits, reminder = rem ?: ReminderEdit(), recordCount = records.countFor(id), key = def.key,
        )
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

    fun update(change: (EditorState) -> EditorState) = _state.update { change(it).copy(errors = emptyList()) }

    fun addField() = update { it.copy(fields = it.fields + FieldEdit(id = ids.newId(), name = "", type = FieldType.TEXT)) }
    fun editField(id: String, change: (FieldEdit) -> FieldEdit) = update { s -> s.copy(fields = s.fields.map { if (it.id == id) change(it) else it }) }

    /** A field that has never been saved is simply dropped; a saved one is archived (its values stay). */
    fun removeField(id: String) = update { s ->
        val f = s.fields.firstOrNull { it.id == id }
        if (f == null || f.isNew) s.copy(fields = s.fields.filter { it.id != id }) else s.copy(fields = s.fields.map { if (it.id == id) it.copy(archived = true) else it })
    }

    fun addOption(fieldId: String, label: String) {
        if (label.isBlank()) return
        editField(fieldId) { it.copy(options = it.options + OptionEdit(ids.newId(), label.trim())) }
    }

    private fun slug(text: String) = text.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "item" }

    fun save() {
        val s = _state.value
        viewModelScope.launch {
            val errors = ArrayList<String>()
            if (s.name.isBlank()) errors += "name_required"
            s.fields.filter { !it.archived && it.name.isBlank() }.forEach { _ -> if ("field_name_required" !in errors) errors += "field_name_required" }
            s.fields.filter { !it.archived && (it.type == FieldType.SINGLE_SELECT || it.type == FieldType.MULTI_SELECT) && it.options.none { o -> !o.archived } }
                .forEach { _ -> if ("options_required" !in errors) errors += "options_required" }
            if (errors.isNotEmpty()) { _state.update { it.copy(errors = errors) }; return@launch }

            val now = clock.nowMillis()
            val old = original
            val defMeta = old?.meta ?: SyncMeta(ids.newId(), now, now, null, device.value)
            val key = old?.key ?: uniqueKey(slug(s.name))
            val def = EventDefinition(
                defMeta, s.categoryId, key, s.name.trim(), s.description.trim(), old?.icon.orEmpty(), old?.colour ?: 0,
                s.mode, s.quickLog, s.archived, old?.sortOrder ?: 0,
            )
            val usedKeys = originalFields.values.map { it.key }.toMutableSet()
            val fields = ArrayList<FieldDefinition>()
            val options = ArrayList<FieldOption>()
            s.fields.forEachIndexed { i, e ->
                val oldF = originalFields[e.id]
                val fieldKey = oldF?.key ?: run {
                    var k = slug(e.name); var n = 2
                    while (k in usedKeys) k = slug(e.name) + "_" + n++
                    usedKeys += k; k
                }
                val meta = oldF?.meta ?: SyncMeta(e.id, now, now, null, device.value)
                val opts = e.options.mapIndexed { j, o ->
                    FieldOption(originalOptions[o.id]?.meta ?: SyncMeta(o.id, now, now, null, device.value), e.id, o.label, sortOrder = j, archived = o.archived)
                }
                options += opts
                fields += FieldDefinition(
                    meta, defMeta.id, fieldKey, e.name.trim(), e.type, oldF?.description.orEmpty(), e.required, defaultJson(e),
                    DefinitionRules.editedConfig(oldF, e.type, e.scale, e.unit),
                    i, e.archived,
                )
            }
            try {
                definitions.saveDefinition(def, fields, options)
                saveReminder(defMeta.id, s.reminder, now)
                val suggestions = if (old == null) SuggestedWidgets.forDefinition(def, fields).map { app.event_scope.dashboard.suggestionTitle(context, it, def.name) to it } else emptyList()
                _state.update { it.copy(saved = true, needsNotificationPermission = s.reminder.enabled, suggestions = suggestions) }
            } catch (ex: ValidationException) {
                _state.update { it.copy(errors = ex.errors.map { e -> e.code }.distinct()) }
            }
        }
    }

    private fun defaultJson(e: FieldEdit): String? {
        val id = e.id
        val values: List<FieldValue> = when (e.type) {
            FieldType.TEXT -> e.defaultText.takeIf { it.isNotBlank() }?.let { listOf(FieldValue(id, text = it)) }
            FieldType.NUMBER, FieldType.RATING, FieldType.DURATION ->
                e.defaultText.replace(',', '.').toDoubleOrNull()?.let { listOf(FieldValue(id, num = it)) }
            FieldType.BOOLEAN -> e.defaultBool?.let { listOf(FieldValue(id, bool = it)) }
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT ->
                e.defaultOptions.filter { d -> e.options.any { it.id == d && !it.archived } }.map { FieldValue(id, optionId = it) }
        } ?: emptyList()
        return FieldDefaults.encode(if (e.type == FieldType.SINGLE_SELECT) values.take(1) else values)
    }

    private suspend fun uniqueKey(base: String): String {
        var k = base; var n = 2
        while (definitions.getDefinitionByKey(k) != null) k = base + "_" + n++
        return k
    }

    private suspend fun saveReminder(definitionId: String, r: ReminderEdit, now: Long) {
        val schedule = ReminderSchedule(r.kind, r.hour, r.minute, r.weekdays)
        val existing = r.existingId?.let { reminders.get(it) }
        if (!r.enabled && existing == null) return
        val meta = existing?.meta ?: SyncMeta(ids.newId(), now, now, null, device.value)
        reminders.save(Reminder(meta, definitionId, schedule.toJson(), r.enabled))
        if (r.enabled) scheduler.schedule(meta.id) else scheduler.cancel(meta.id)
    }

    /** Adds the suggestions the user ticked to the dashboard. */
    fun addSuggested(chosen: List<SuggestedWidgets.Suggestion>) {
        viewModelScope.launch { dashboards.addSuggestions(context, ids, clock, device.value, _state.value.name.trim(), chosen) }
    }

    fun delete() {
        val id = definitionId ?: return
        viewModelScope.launch {
            reminders.forDefinition(id)?.let { scheduler.cancel(it.meta.id); reminders.delete(it.meta.id) }
            definitions.deleteDefinition(id)
            _state.update { it.copy(deleted = true) }
        }
    }
}
