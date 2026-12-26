package app.event_scope.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.event_scope.R
import app.event_scope.core.model.EventDefinition
import app.event_scope.core.model.EventMode
import app.event_scope.ui.theme.Ops

/** Record button sheet: one-tap types first, then a searchable list of every type, which opens the form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordSheet(
    types: List<EventDefinition>,
    onQuickLog: (EventDefinition) -> Unit,
    onOpenForm: (EventDefinition) -> Unit,
    onNewType: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Ops.colors
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.panel) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (types.isEmpty()) {
                Text(stringResource(R.string.record_empty), color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onNewType), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.defs_new), color = c.link, fontSize = 14.sp)
                }
                return@Column
            }
            val quick = types.filter { it.quickLog }
            if (quick.isNotEmpty()) {
                Text(stringResource(R.string.record_quick), color = c.muted, fontSize = 12.sp)
                quick.forEach { d -> TypeRow(d, stringResource(if (d.mode == EventMode.POINT) R.string.record_tap_log else R.string.record_tap_start)) { onQuickLog(d) } }
            }
            Text(stringResource(R.string.record_all), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.record_search)) }, modifier = Modifier.fillMaxWidth())
            types.filter { it.name.contains(query.trim(), ignoreCase = true) }.forEach { d -> TypeRow(d, stringResource(R.string.record_open_form)) { onOpenForm(d) } }
        }
    }
}

@Composable
private fun TypeRow(d: EventDefinition, hint: String, onClick: () -> Unit) {
    val c = Ops.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(d.name, color = c.textStrong, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(hint, color = c.muted, fontSize = 12.sp)
    }
}
