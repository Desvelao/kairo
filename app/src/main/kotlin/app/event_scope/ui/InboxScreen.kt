package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.InboxViewModel
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

/** Review inbox: confirm, edit then confirm, discard, confirm all from a source, or always trust it. */
@Composable
fun InboxScreen(onOpen: (String) -> Unit, onEdit: (String) -> Unit, vm: InboxViewModel = hiltViewModel()) {
    val groups by vm.groups.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (groups.isEmpty()) OpsPanel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.inbox_empty), color = c.muted, fontSize = 13.sp) }
        Text(stringResource(R.string.inbox_hint), color = c.muted, fontSize = 11.sp)
        groups.forEach { g ->
            OpsPanel(Modifier.fillMaxWidth(), title = sourceLabel(g.source)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    OpsButton(stringResource(R.string.inbox_confirm_all), { vm.confirm(g.items.map { it.record.meta.id }) })
                    OpsButton(stringResource(R.string.inbox_trust), { vm.trust(g) })
                }
                g.items.forEach { item ->
                    val r = item.record
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(r.meta.id) }) {
                            Text(item.name, color = c.textStrong, fontSize = 14.sp)
                            Text(
                                DateUtils.formatDateTime(context, r.startAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH) + (r.endAt?.let { " · " + formatDuration((it - r.startAt) / 1000) } ?: ""),
                                color = c.muted, fontSize = 12.sp,
                            )
                            if (r.notes.isNotBlank()) Text(r.notes, color = c.text, fontSize = 12.sp, maxLines = 1)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpsButton(stringResource(R.string.inbox_confirm), { vm.confirm(listOf(r.meta.id)) })
                            OpsButton(stringResource(R.string.edit), { onEdit(r.meta.id) })
                            OpsButton(stringResource(R.string.inbox_discard), { vm.discard(listOf(r.meta.id)) })
                        }
                    }
                }
            }
        }
    }
}

/** Dashboard badge: how many automatic captures wait for review. */
@Composable
fun InboxBadge(onOpen: () -> Unit, vm: InboxViewModel = hiltViewModel()) {
    val n by vm.pendingCount.collectAsState()
    if (n == 0) return
    val c = Ops.colors
    OpsPanel(Modifier.fillMaxWidth(), accentEdge = c.blue) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.inbox_waiting, n, n), color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            OpsButton(stringResource(R.string.inbox_review), onOpen)
        }
    }
}
