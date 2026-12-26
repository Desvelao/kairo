package app.event_scope.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import app.event_scope.capture.IngestLogViewModel
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

/** What every automation, link, tag or import asked for and what became of it, newest first. */
@Composable
fun IngestLogScreen(vm: IngestLogViewModel = hiltViewModel()) {
    val entries by vm.entries.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    val list = entries ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.ingest_log_title)) {
            if (list.isEmpty()) Text(stringResource(R.string.ingest_log_empty), color = c.muted, fontSize = 13.sp)
            list.forEach { e ->
                val ok = e.outcome != "rejected"
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    // the outcome is spelled out, never only coloured
                    Text(
                        (e.source?.let { sourceLabel(it) } ?: "?") + " · " + outcomeLabel(e.outcome),
                        color = if (ok) c.textStrong else c.red, fontSize = 14.sp,
                    )
                    Text(
                        DateUtils.formatDateTime(context, e.receivedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                        color = c.muted, fontSize = 12.sp,
                    )
                    if (!e.error.isNullOrBlank()) Text(e.error!!, color = c.text, fontSize = 12.sp)
                }
            }
        }
        if (list.isNotEmpty()) OpsButton(stringResource(R.string.ingest_log_clear), vm::clear)
    }
}

@Composable
private fun outcomeLabel(outcome: String) = stringResource(
    when (outcome) {
        "saved" -> R.string.ingest_out_saved
        "saved_inbox" -> R.string.ingest_out_inbox
        "updated" -> R.string.ingest_out_updated
        "stopped" -> R.string.ingest_out_stopped
        "rejected" -> R.string.ingest_out_rejected
        "skipped" -> R.string.ingest_out_skipped
        else -> R.string.ingest_out_other
    },
)
