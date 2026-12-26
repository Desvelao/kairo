@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.EventsViewModel
import app.event_scope.capture.RangeChoice
import app.event_scope.core.model.RecordSort
import app.event_scope.core.model.RecordStatus
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsChip
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

@Composable
fun EventsScreen(onOpen: (String) -> Unit, onDeleteMany: (List<String>) -> Unit, vm: EventsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    val list = rememberLazyListState()
    var confirm by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<app.event_scope.core.model.SavedFilter?>(null) }
    val selecting = s.selected.isNotEmpty()

    // next page when the last rows come into view
    LaunchedEffect(list, s.rows.size) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (last >= s.rows.size - 8) vm.loadMore() }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        if (selecting) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pluralStringResource(R.plurals.events_selected, s.selected.size, s.selected.size), color = c.textStrong, fontSize = 14.sp, modifier = Modifier.weight(1f))
                OpsButton(stringResource(R.string.delete), { confirm = true })
                OpsButton(stringResource(R.string.cancel), vm::clearSelection)
            }
        } else {
            OutlinedTextField(
                s.text, { v -> vm.update { it.copy(text = v) } }, singleLine = true, label = { Text(stringResource(R.string.record_search)) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterMenu(stringResource(R.string.filter_type), if (s.types.isEmpty()) stringResource(R.string.filter_all) else s.types.size.toString()) {
                    s.definitions.forEach { d -> CheckItem(d.name, d.meta.id in s.types) { vm.update { st -> st.copy(types = if (d.meta.id in st.types) st.types - d.meta.id else st.types + d.meta.id) } } }
                }
                if (s.allCategories.isNotEmpty()) FilterMenu(stringResource(R.string.filter_by_category), if (s.categories.isEmpty()) stringResource(R.string.filter_all) else s.categories.size.toString()) {
                    s.allCategories.forEach { cat -> CheckItem(cat.name, cat.meta.id in s.categories) { vm.update { st -> st.copy(categories = if (cat.meta.id in st.categories) st.categories - cat.meta.id else st.categories + cat.meta.id) } } }
                }
                FilterMenu(stringResource(R.string.filter_tag), if (s.tags.isEmpty()) stringResource(R.string.filter_all) else s.tags.size.toString()) {
                    if (s.allTags.isEmpty()) DropdownMenuItem({ Text(stringResource(R.string.filters_none_available)) }, {})
                    s.allTags.forEach { t -> CheckItem(t.name, t.meta.id in s.tags) { vm.update { st -> st.copy(tags = if (t.meta.id in st.tags) st.tags - t.meta.id else st.tags + t.meta.id) } } }
                }
                FilterMenu(stringResource(R.string.dash_range), rangeLabel(s.range)) {
                    RangeChoice.entries.forEach { r -> DropdownMenuItem({ Text(rangeLabel(r)) }, { vm.update { it.copy(range = r) } }) }
                }
                FilterMenu(stringResource(R.string.filter_status), statusLabel(s.status)) {
                    RecordStatus.entries.forEach { st -> DropdownMenuItem({ Text(statusLabel(st)) }, { vm.update { it.copy(status = st) } }) }
                }
                FilterMenu(stringResource(R.string.filter_sort), sortLabel(s.sort)) {
                    RecordSort.entries.forEach { st -> DropdownMenuItem({ Text(sortLabel(st)) }, { vm.update { it.copy(sort = st) } }) }
                }
                FilterMenu(stringResource(R.string.saved_title), if (s.saved.isEmpty()) stringResource(R.string.saved_none) else s.saved.size.toString()) { close ->
                    DropdownMenuItem({ Text(stringResource(R.string.saved_save)) }, { close(); naming = true }, enabled = s.filtered)
                    s.saved.forEach { f ->
                        DropdownMenuItem(
                            { Text(f.name) }, { close(); vm.applySearch(f) },
                            trailingIcon = {
                                Box(Modifier.size(48.dp).clickable(role = Role.Button) { close(); deleting = f }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Delete, stringResource(R.string.saved_delete, f.name), tint = c.text, modifier = Modifier.size(20.dp))
                                }
                            },
                        )
                    }
                }
            }
            if (s.loaded) Text(
                pluralStringResource(if (s.filtered) R.plurals.events_count_filtered else R.plurals.events_count, s.total, s.total),
                color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        if (s.loaded && s.rows.isEmpty()) {
            OpsPanel(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(stringResource(if (s.filtered) R.string.events_none_match else R.string.placeholder_events), color = c.muted, fontSize = 13.sp)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(s.rows, key = { it.record.meta.id }) { row ->
                val r = row.record
                val picked = r.meta.id in s.selected
                OpsPanel(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(
                            role = Role.Button, onClick = { if (selecting) vm.toggle(r.meta.id) else onOpen(r.meta.id) }, onLongClick = { vm.toggle(r.meta.id) },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selecting) Checkbox(picked, null, Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.name, color = c.textStrong, fontSize = 14.sp)
                            val whenText = DateUtils.formatDateTime(context, r.startAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
                            val end = r.endAt
                            val running = row.isDuration && end == null
                            val detail = when { running -> stringResource(R.string.form_in_progress); row.isDuration && end != null -> formatDuration((end - r.startAt) / 1000); else -> null }
                            Text(listOfNotNull(whenText, detail).joinToString(" · "), color = if (running) c.orange else c.muted, fontSize = 12.sp)
                            if (r.notes.isNotBlank()) Text(r.notes, color = c.text, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.saved_save)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.saved_name)) }) },
            confirmButton = { TextButton({ naming = false; vm.saveSearch(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.form_save)) } },
            dismissButton = { TextButton({ naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.saved_delete, f.name)) },
            confirmButton = { TextButton({ deleting = null; vm.deleteSearch(f.meta.id) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(pluralStringResource(R.plurals.events_delete_title, s.selected.size, s.selected.size)) },
        text = { Text(stringResource(R.string.events_delete_text)) },
        confirmButton = { TextButton({ confirm = false; onDeleteMany(s.selected.toList()); vm.clearSelection() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FilterMenu(key: String, value: String, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OpsChip(key, value, onClick = { open = true })
        DropdownMenu(open, { open = false }) { items { open = false } }
    }
}

@Composable
private fun CheckItem(label: String, checked: Boolean, onToggle: () -> Unit) {
    DropdownMenuItem({ Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, null); Text(label, modifier = Modifier.padding(start = 8.dp)) } }, onToggle)
}

@Composable
private fun rangeLabel(r: RangeChoice) = stringResource(
    when (r) { RangeChoice.ANY -> R.string.range_any; RangeChoice.TODAY -> R.string.range_today; RangeChoice.DAYS_7 -> R.string.range_7; RangeChoice.DAYS_30 -> R.string.range_30; RangeChoice.DAYS_90 -> R.string.range_90 },
)

@Composable
private fun statusLabel(s: RecordStatus) = stringResource(when (s) { RecordStatus.ALL -> R.string.filter_all; RecordStatus.RUNNING -> R.string.status_running; RecordStatus.COMPLETED -> R.string.status_completed })

@Composable
private fun sortLabel(s: RecordSort) = stringResource(
    when (s) { RecordSort.NEWEST -> R.string.sort_newest; RecordSort.OLDEST -> R.string.sort_oldest; RecordSort.LONGEST -> R.string.sort_longest; RecordSort.SHORTEST -> R.string.sort_shortest },
)

fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
