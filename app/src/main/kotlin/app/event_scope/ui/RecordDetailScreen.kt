package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.R
import app.event_scope.capture.RecordDetailViewModel
import app.event_scope.core.model.EventMode
import app.event_scope.core.model.SourceKind
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsButtonKind
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops
import java.time.ZoneId

@Composable
fun RecordDetailScreen(onEdit: (String) -> Unit, onDuplicate: (String) -> Unit, onDelete: (String, String) -> Unit, vm: RecordDetailViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    val r = s.record
    val def = s.definition
    if (s.loading) return
    if (r == null || def == null) {
        OpsPanel(Modifier.fillMaxWidth().padding(8.dp)) { Text(stringResource(R.string.detail_gone), color = c.muted, fontSize = 13.sp) }
        return
    }
    fun stamp(ms: Long, zone: String?) = DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR) +
        (zone?.takeIf { it != ZoneId.systemDefault().id }?.let { " ($it)" } ?: "")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth(), title = def.name) {
            Line(stringResource(if (def.mode == EventMode.POINT) R.string.form_when else R.string.form_start), stamp(r.startAt, r.startZone))
            if (def.mode == EventMode.DURATION) {
                val end = r.endAt
                if (end != null) {
                    Line(stringResource(R.string.form_end), stamp(end, r.endZone))
                    Line(stringResource(R.string.detail_duration), formatDuration((end - r.startAt) / 1000))
                } else Line(stringResource(R.string.detail_status), stringResource(R.string.form_in_progress))
            }
        }
        if (s.values.isNotEmpty()) OpsPanel(Modifier.fillMaxWidth()) {
            s.values.forEach { Line(it.field.name + if (it.field.archived) " (" + stringResource(R.string.detail_archived) + ")" else "", it.text) }
        }
        if (s.tags.isNotEmpty() || r.notes.isNotBlank()) OpsPanel(Modifier.fillMaxWidth()) {
            if (s.tags.isNotEmpty()) Line(stringResource(R.string.form_tags), s.tags.joinToString(", "))
            if (r.notes.isNotBlank()) Line(stringResource(R.string.form_notes), r.notes)
        }
        OpsPanel(Modifier.fillMaxWidth()) {
            Line(stringResource(R.string.detail_source), sourceLabel(r.source) + if (r.userEdited) " · " + stringResource(R.string.detail_edited) else "")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpsButton(stringResource(R.string.edit), { onEdit(r.meta.id) })
            OpsButton(stringResource(R.string.detail_duplicate), { onDuplicate(r.meta.id) })
            OpsButton(stringResource(R.string.delete), { onDelete(r.meta.id, def.name) }, kind = OpsButtonKind.Danger)
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    val c = Ops.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = c.muted, fontSize = 12.sp, modifier = Modifier.weight(0.4f))
        Text(value, color = c.textStrong, fontSize = 13.sp, modifier = Modifier.weight(0.6f))
    }
}

@Composable
fun sourceLabel(s: SourceKind) = stringResource(
    when (s) {
        SourceKind.FORM -> R.string.source_form; SourceKind.QUICK_LOG -> R.string.source_quick; SourceKind.WIDGET -> R.string.source_widget
        SourceKind.NFC -> R.string.source_nfc; SourceKind.SHORTCUT -> R.string.source_shortcut; SourceKind.INTENT_API -> R.string.source_intent
        SourceKind.DEEP_LINK -> R.string.source_deep_link; SourceKind.IMPORT -> R.string.source_import
    },
)
