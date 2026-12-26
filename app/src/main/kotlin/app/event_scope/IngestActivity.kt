package app.event_scope

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.event_scope.ui.SettingsStore
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.AppTheme
import app.event_scope.ui.theme.Ops
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay

/**
 * The one door for automation apps (Intent API), links, NFC tags and shortcuts. It floats over the current screen, asks only
 * when it must (first use of a caller, a link that is not one-tap), and shows the outcome with Undo for five seconds.
 * An app that started it for a result gets `status`, `record_id` and `error` back.
 */
@AndroidEntryPoint
class IngestActivity : AppCompatActivity() {
    private val vm: IngestViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.start(intent, callingActivity?.packageName)
        val store = SettingsStore(this)
        setContent {
            AppTheme(store.themeMode) {
                val ui by vm.ui.collectAsState()
                val result by vm.result.collectAsState()
                // hand the result back as soon as there is one, so an automation is never kept waiting
                LaunchedEffect(result) {
                    result?.let { r ->
                        setResult(
                            if (r.status in setOf("saved", "inbox", "updated", "stopped")) Activity.RESULT_OK else Activity.RESULT_CANCELED,
                            Intent().putExtra("status", r.status).putExtra("record_id", r.recordId).putExtra("error", r.error),
                        )
                    }
                }
                LaunchedEffect(ui) { if (ui is IngestUi.Done) { delay(5_000); finish() } }
                Box(Modifier.fillMaxSize().clickable(enabled = ui !is IngestUi.Approve && ui !is IngestUi.Confirm) { finish() }, contentAlignment = Alignment.BottomCenter) {
                    Card(ui)
                }
            }
        }
    }

    @Composable
    private fun Card(ui: IngestUi) {
        val c = Ops.colors
        OpsPanel(Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (ui) {
                    IngestUi.Working -> Text(stringResource(R.string.widget_loading), color = c.muted, fontSize = 13.sp)
                    is IngestUi.Approve -> {
                        Text(stringResource(R.string.approve_title, ui.label), color = c.textStrong, fontSize = 15.sp)
                        Text(stringResource(if (ui.certChanged) R.string.approve_cert_changed else R.string.approve_text, ui.label), color = c.text, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpsButton(stringResource(R.string.approve_allow), { vm.approve(false) })
                            OpsButton(stringResource(R.string.approve_deny), { vm.deny(); finish() })
                        }
                        OpsButton(stringResource(R.string.approve_allow_trust), { vm.approve(true) })
                        Text(stringResource(R.string.approve_review_hint), color = c.muted, fontSize = 11.sp)
                    }
                    is IngestUi.Confirm -> {
                        Text(stringResource(R.string.confirm_link_title, ui.typeName), color = c.textStrong, fontSize = 15.sp)
                        // a link can carry any number of fields: they scroll, the buttons below stay on screen
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ui.request.fields.isNotEmpty()) Text(ui.request.fields.entries.joinToString("\n") { "${it.key}: ${it.value}" }, color = c.text, fontSize = 13.sp)
                            if (ui.request.notes.isNotBlank()) Text(ui.request.notes, color = c.text, fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpsButton(stringResource(R.string.form_save), { vm.confirm() })
                            OpsButton(stringResource(R.string.cancel), { vm.cancel(); finish() })
                        }
                    }
                    is IngestUi.Done -> {
                        Text(
                            stringResource(
                                when { ui.inbox -> R.string.ingest_inbox; ui.kind == IngestUi.Done.Kind.STARTED -> R.string.toast_started; ui.kind == IngestUi.Done.Kind.STOPPED -> R.string.toast_stopped; else -> R.string.toast_logged },
                                ui.title,
                            ),
                            color = c.green, fontSize = 15.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ui.canUndo && ui.recordId != null) OpsButton(stringResource(R.string.undo), { vm.undo(ui.recordId); finish() })
                            OpsButton(stringResource(R.string.ingest_close), { finish() })
                        }
                    }
                    is IngestUi.Failed -> {
                        Text(stringResource(failureText(ui.code)), color = c.red, fontSize = 14.sp)
                        ui.detail?.let { Text(it, color = c.muted, fontSize = 12.sp) }
                        OpsButton(stringResource(R.string.ingest_close), { finish() })
                    }
                }
            }
        }
    }

    private fun failureText(code: String) = when (code) {
        "unknown_type" -> R.string.ingest_err_unknown_type
        "unknown_field" -> R.string.ingest_err_unknown_field
        "unknown_option" -> R.string.ingest_err_unknown_option
        "bad_value" -> R.string.err_bad_value
        "missing_type" -> R.string.ingest_err_missing_type
        "bad_time" -> R.string.ingest_err_bad_time
        "source_paused" -> R.string.ingest_err_paused
        "nothing_running" -> R.string.ingest_err_nothing_running
        "not_a_duration" -> R.string.ingest_err_not_duration
        "type_archived" -> R.string.ingest_err_archived
        "needs_result" -> R.string.ingest_err_needs_result
        "denied" -> R.string.ingest_err_denied
        "tombstone" -> R.string.ingest_err_tombstone
        "user_edited" -> R.string.ingest_err_user_edited
        "validation" -> R.string.err_generic
        else -> R.string.err_generic
    }
}
