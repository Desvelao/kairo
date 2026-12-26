@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.event_scope.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.DefinitionEditorViewModel
import app.event_scope.capture.DefinitionsViewModel
import app.event_scope.capture.FieldEdit
import app.event_scope.capture.Template
import app.event_scope.core.model.Category
import app.event_scope.core.model.EventMode
import app.event_scope.core.model.FieldType
import app.event_scope.core.model.ReminderSchedule
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsButtonKind
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

@Composable
fun DefinitionsScreen(onNew: () -> Unit, onEdit: (String) -> Unit, vm: DefinitionsViewModel = hiltViewModel()) {
    val all by vm.all.collectAsState()
    val c = Ops.colors
    val list = all ?: return
    var showArchived by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (list.isEmpty() || picking) {
            TemplateGallery(vm.templates, onAdd = { vm.install(it); picking = false }, onCancel = if (list.isEmpty()) null else ({ picking = false }))
        }
        if (list.isEmpty()) {
            OpsButton(stringResource(R.string.defs_start_empty), onNew)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpsButton(stringResource(R.string.defs_new), onNew)
            if (!picking) OpsButton(stringResource(R.string.defs_templates), { picking = true })
        }
        val active = list.filter { !it.archived }
        val categories by vm.categories.collectAsState()
        val known = categories.map { it.meta.id }.toSet()
        if (categories.isEmpty()) {
            OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.defs_active)) {
                if (active.isEmpty()) Text(stringResource(R.string.defs_none_active), color = c.muted, fontSize = 13.sp)
                active.forEach { d -> DefinitionRow(d.name, d.mode, d.quickLog) { onEdit(d.meta.id) } }
            }
        } else {
            // a deleted category leaves a dangling id: its types simply show as uncategorized
            categories.forEach { cat ->
                val inCat = active.filter { it.categoryId == cat.meta.id }
                if (inCat.isNotEmpty()) OpsPanel(Modifier.fillMaxWidth(), title = cat.name) {
                    inCat.forEach { d -> DefinitionRow(d.name, d.mode, d.quickLog) { onEdit(d.meta.id) } }
                }
            }
            val loose = active.filter { it.categoryId == null || it.categoryId !in known }
            if (loose.isNotEmpty()) OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.category_none)) {
                loose.forEach { d -> DefinitionRow(d.name, d.mode, d.quickLog) { onEdit(d.meta.id) } }
            }
        }
        CategoriesPanel(categories, vm)
        val archived = list.filter { it.archived }
        if (archived.isNotEmpty()) {
            OpsButton(stringResource(if (showArchived) R.string.defs_hide_archived else R.string.defs_show_archived, archived.size), { showArchived = !showArchived })
            if (showArchived) OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.defs_archived)) {
                archived.forEach { d -> DefinitionRow(d.name, d.mode, d.quickLog) { onEdit(d.meta.id) } }
            }
        }
    }
}

/** Add, rename and delete categories. Deleting one never touches its event types or their records. */
@Composable
private fun CategoriesPanel(categories: List<Category>, vm: DefinitionsViewModel) {
    val c = Ops.colors
    var editing by remember { mutableStateOf<Category?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Category?>(null) }
    OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.categories_title)) {
        if (categories.isEmpty()) Text(stringResource(R.string.categories_hint), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        categories.forEach { cat ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(cat.name, color = c.textStrong, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton({ editing = cat }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.category_rename)) }
                TextButton({ deleting = cat }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.delete)) }
            }
        }
        OpsButton(stringResource(R.string.category_add), { adding = true }, Modifier.padding(top = 6.dp))
    }
    if (adding || editing != null) {
        val target = editing
        var name by remember(target) { mutableStateOf(target?.name.orEmpty()) }
        val close = { adding = false; editing = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(if (target == null) R.string.category_add else R.string.category_rename)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.category_name)) }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ vm.saveCategory(target, name); close() }, enabled = name.isNotBlank()) { Text(stringResource(R.string.form_save)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { cat ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.category_delete_title, cat.name)) },
            text = { Text(stringResource(R.string.category_delete_body)) },
            confirmButton = { TextButton({ vm.deleteCategory(cat); deleting = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DefinitionRow(name: String, mode: EventMode, quick: Boolean, onClick: () -> Unit) {
    val c = Ops.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, color = c.textStrong, fontSize = 14.sp)
            Text(
                stringResource(if (mode == EventMode.POINT) R.string.mode_point else R.string.mode_duration) + if (quick) " · " + stringResource(R.string.quick_log) else "",
                color = c.muted, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun TemplateGallery(templates: List<Template>, onAdd: (List<Template>) -> Unit, onCancel: (() -> Unit)?) {
    val c = Ops.colors
    var chosen by remember { mutableStateOf(templates.map { it.key }.toSet()) }
    OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.templates_title)) {
        Text(stringResource(R.string.templates_hint), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        templates.forEach { t ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { chosen = if (t.key in chosen) chosen - t.key else chosen + t.key }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(t.key in chosen, null)
                Column(Modifier.padding(start = 8.dp)) {
                    Text(t.name, color = c.textStrong, fontSize = 14.sp)
                    Text(t.description, color = c.muted, fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpsButton(stringResource(R.string.templates_add), { onAdd(templates.filter { it.key in chosen }) }, enabled = chosen.isNotEmpty())
            onCancel?.let { OpsButton(stringResource(R.string.cancel), it) }
        }
    }
}

@Composable
fun DefinitionEditorScreen(onDone: () -> Unit, requestNotifications: () -> Unit, vm: DefinitionEditorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    var suggestionsDone by remember { mutableStateOf(false) }
    LaunchedEffect(s.saved, s.deleted, suggestionsDone) {
        if (s.saved && s.needsNotificationPermission) requestNotifications()
        if ((s.saved && (s.suggestions.isEmpty() || suggestionsDone)) || s.deleted) onDone()
    }
    if (s.saved && s.suggestions.isNotEmpty() && !suggestionsDone) {
        var chosen by remember { mutableStateOf(s.suggestions.indices.toSet()) }
        AlertDialog(
            onDismissRequest = { suggestionsDone = true },
            title = { Text(stringResource(R.string.suggest_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.suggest_text), color = Ops.colors.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    s.suggestions.forEachIndexed { i, (title, _) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { chosen = if (i in chosen) chosen - i else chosen + i }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(i in chosen, null)
                            Text(title, color = Ops.colors.text, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ vm.addSuggested(s.suggestions.filterIndexed { i, _ -> i in chosen }.map { it.second }); suggestionsDone = true }) { Text(stringResource(R.string.suggest_add)) } },
            dismissButton = { TextButton({ suggestionsDone = true }) { Text(stringResource(R.string.suggest_skip)) } },
        )
    }
    if (s.loading) return
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth()) {
            OutlinedTextField(s.name, { v -> vm.update { it.copy(name = v) } }, label = { Text(stringResource(R.string.editor_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = "name_required" in s.errors)
            OutlinedTextField(s.description, { v -> vm.update { it.copy(description = v) } }, label = { Text(stringResource(R.string.editor_description)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            val categories by vm.categories.collectAsState()
            if (categories.isNotEmpty()) {
                Text(stringResource(R.string.editor_category), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OpsFilterChip(s.categoryId == null || categories.none { it.meta.id == s.categoryId }, { vm.update { it.copy(categoryId = null) } }, { Text(stringResource(R.string.category_none)) }, Modifier.heightIn(min = 48.dp))
                    categories.forEach { cat ->
                        OpsFilterChip(s.categoryId == cat.meta.id, { vm.update { it.copy(categoryId = cat.meta.id) } }, { Text(cat.name) }, Modifier.heightIn(min = 48.dp))
                    }
                }
            }
            Text(stringResource(R.string.editor_mode), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(EventMode.POINT to R.string.mode_point, EventMode.DURATION to R.string.mode_duration).forEachIndexed { i, (m, label) ->
                    SegmentedButton(s.mode == m, { vm.update { it.copy(mode = m) } }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(label)) }
                }
            }
            if (s.recordCount > 0) Text(stringResource(R.string.editor_mode_locked), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            SwitchRow(stringResource(R.string.editor_quick_log), s.quickLog) { v -> vm.update { it.copy(quickLog = v) } }
            Text(stringResource(R.string.editor_quick_log_hint), color = c.muted, fontSize = 11.sp)
            if (!s.isNew) SwitchRow(stringResource(R.string.editor_archived), s.archived) { v -> vm.update { it.copy(archived = v) } }
        }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.editor_fields)) {
            s.fields.filter { !it.archived }.forEach { f -> FieldEditor(f, vm) }
            s.fields.filter { it.archived }.takeIf { it.isNotEmpty() }?.let { arch ->
                Text(stringResource(R.string.editor_archived_fields, arch.joinToString { it.name }), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
            OpsButton(stringResource(R.string.editor_add_field), vm::addField, Modifier.padding(top = 8.dp))
        }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.editor_reminder)) { ReminderEditor(s.reminder) { change -> vm.update { it.copy(reminder = change(it.reminder)) } } }

        val errorTexts = s.errors.map { editorError(it) }
        if (errorTexts.isNotEmpty()) Text(errorTexts.joinToString("\n"), color = c.red, fontSize = 13.sp)
        OpsButton(stringResource(R.string.form_save), vm::save, kind = OpsButtonKind.Primary)
        var nfc by remember { mutableStateOf(false) }
        if (!s.isNew) OpsButton(stringResource(R.string.nfc_write), { nfc = true })
        if (!s.isNew) OpsButton(stringResource(R.string.editor_delete), { confirmDelete = true }, kind = OpsButtonKind.Danger)
        if (nfc) NfcWriteDialog(
            "${app.event_scope.BuildConfig.DEEP_LINK_SCHEME}://${if (s.mode == EventMode.DURATION) "toggle" else "log"}?type=${android.net.Uri.encode(s.key)}",
        ) { nfc = false }
    }

    if (confirmDelete) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.editor_delete_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.editor_delete_warning, s.recordCount))
                    OutlinedTextField(typed, { typed = it }, singleLine = true, label = { Text(stringResource(R.string.editor_delete_type, s.name)) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton({ confirmDelete = false; vm.delete() }, enabled = typed.trim() == s.name.trim()) { Text(stringResource(R.string.editor_delete)) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun editorError(code: String) = stringResource(
    when (code) {
        "name_required" -> R.string.err_name_required
        "field_name_required" -> R.string.err_field_name_required
        "options_required" -> R.string.err_options_required
        "mode_locked" -> R.string.err_mode_locked
        "type_locked" -> R.string.err_type_locked
        "quick_log_needs_defaults" -> R.string.err_quick_log_needs_defaults
        else -> R.string.err_generic
    },
)

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ops.colors.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
private fun FieldEditor(f: FieldEdit, vm: DefinitionEditorViewModel) {
    val c = Ops.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(f.name, { v -> vm.editField(f.id) { it.copy(name = v) } }, label = { Text(stringResource(R.string.editor_field_name)) }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton({ vm.removeField(f.id) }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = c.red)) { Text(stringResource(R.string.editor_remove)) }
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            OpsButton(typeLabel(f.type), { menu = true }, Modifier.padding(top = 6.dp))
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                FieldType.entries.forEach { t -> androidx.compose.material3.DropdownMenuItem({ Text(typeLabel(t)) }, { menu = false; vm.editField(f.id) { it.copy(type = t) } }) }
            }
        }
        SwitchRow(stringResource(R.string.editor_required), f.required) { v -> vm.editField(f.id) { it.copy(required = v) } }
        when (f.type) {
            FieldType.TEXT -> OutlinedTextField(f.defaultText, { v -> vm.editField(f.id) { it.copy(defaultText = v) } }, label = { Text(stringResource(R.string.editor_default)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            FieldType.NUMBER, FieldType.DURATION -> {
                OutlinedTextField(f.defaultText, { v -> vm.editField(f.id) { it.copy(defaultText = v) } }, label = { Text(stringResource(R.string.editor_default)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (f.type == FieldType.NUMBER) OutlinedTextField(f.unit, { v -> vm.editField(f.id) { it.copy(unit = v) } }, label = { Text(stringResource(R.string.editor_unit)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            FieldType.RATING -> {
                Text(stringResource(R.string.editor_scale), color = c.muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 10).forEach { n -> OpsFilterChip(f.scale == n, { vm.editField(f.id) { it.copy(scale = n) } }, { Text(n.toString()) }, Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)) } }
                OutlinedTextField(f.defaultText, { v -> vm.editField(f.id) { it.copy(defaultText = v) } }, label = { Text(stringResource(R.string.editor_default)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            FieldType.BOOLEAN -> {
                Text(stringResource(R.string.editor_default), color = c.muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to R.string.editor_default_none, true to R.string.form_yes, false to R.string.form_no).forEach { (v, l) ->
                        OpsFilterChip(f.defaultBool == v, { vm.editField(f.id) { it.copy(defaultBool = v) } }, { Text(stringResource(l)) }, Modifier.heightIn(min = 48.dp))
                    }
                }
            }
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> {
                Text(stringResource(R.string.editor_options), color = c.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    f.options.filter { !it.archived }.forEach { o ->
                        val on = o.id in f.defaultOptions
                        OpsFilterChip(on, {
                            vm.editField(f.id) { fe -> fe.copy(defaultOptions = if (fe.type == FieldType.SINGLE_SELECT) (if (on) emptySet() else setOf(o.id)) else if (on) fe.defaultOptions - o.id else fe.defaultOptions + o.id) }
                        }, { Text(o.label) }, Modifier.heightIn(min = 48.dp), trailingIcon = { Text("×", modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 32.dp).clickable { vm.editField(f.id) { fe -> fe.copy(options = fe.options.map { if (it.id == o.id) it.copy(archived = true) else it }, defaultOptions = fe.defaultOptions - o.id) } }.padding(start = 4.dp)) })
                    }
                }
                Text(stringResource(R.string.editor_options_hint), color = c.muted, fontSize = 11.sp)
                var newOption by remember(f.id) { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newOption, { newOption = it }, label = { Text(stringResource(R.string.editor_new_option)) }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton({ vm.addOption(f.id, newOption); newOption = "" }, enabled = newOption.isNotBlank()) { Text(stringResource(R.string.editor_add)) }
                }
            }
        }
    }
}

@Composable
private fun typeLabel(t: FieldType) = stringResource(
    when (t) {
        FieldType.TEXT -> R.string.type_text
        FieldType.NUMBER -> R.string.type_number
        FieldType.BOOLEAN -> R.string.type_boolean
        FieldType.SINGLE_SELECT -> R.string.type_single
        FieldType.MULTI_SELECT -> R.string.type_multi
        FieldType.RATING -> R.string.type_rating
        FieldType.DURATION -> R.string.type_duration
    },
)

@Composable
private fun ReminderEditor(r: app.event_scope.capture.ReminderEdit, onChange: ((app.event_scope.capture.ReminderEdit) -> app.event_scope.capture.ReminderEdit) -> Unit) {
    val c = Ops.colors
    var picking by remember { mutableStateOf(false) }
    SwitchRow(stringResource(R.string.reminder_enable), r.enabled) { v -> onChange { it.copy(enabled = v) } }
    if (!r.enabled) return
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(ReminderSchedule.Kind.AT_TIME to R.string.reminder_at_time, ReminderSchedule.Kind.IF_NOT_LOGGED to R.string.reminder_if_not_logged).forEachIndexed { i, (k, l) ->
            SegmentedButton(r.kind == k, { onChange { it.copy(kind = k) } }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(l)) }
        }
    }
    OpsButton("%02d:%02d".format(r.hour, r.minute), { picking = true }, Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.reminder_days), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    val names = listOf(R.string.day_mon, R.string.day_tue, R.string.day_wed, R.string.day_thu, R.string.day_fri, R.string.day_sat, R.string.day_sun)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, n ->
            val day = i + 1
            OpsFilterChip(day in r.weekdays, { onChange { it.copy(weekdays = if (day in it.weekdays) it.weekdays - day else it.weekdays + day) } }, { Text(stringResource(n)) }, Modifier.heightIn(min = 48.dp))
        }
    }
    Text(stringResource(R.string.reminder_days_hint), color = c.muted, fontSize = 11.sp)
    Text(stringResource(R.string.reminder_drift), color = c.muted, fontSize = 11.sp)
    if (picking) {
        val st = rememberTimePickerState(r.hour, r.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = { TextButton({ onChange { it.copy(hour = st.hour, minute = st.minute) }; picking = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ picking = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimeOfDayPicker(st) },
        )
    }
}
