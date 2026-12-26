package app.event_scope.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.BuildConfig
import app.event_scope.R
import app.event_scope.capture.IntegrationsViewModel
import app.event_scope.core.model.FieldType
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops

/** Settings → Integrations: who may log events, how a caller reaches the app, and the keys to use. */
@Composable
fun IntegrationsScreen(onInbox: () -> Unit, onLog: () -> Unit, vm: IntegrationsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val c = Ops.colors
    val context = LocalContext.current
    val example = s.types.firstOrNull()
    val key = example?.definition?.key ?: "coffee"
    // an example value of 2 only makes sense for a number-like field
    val fieldKey = (example?.fieldKeys?.firstOrNull { it.second in setOf(FieldType.NUMBER, FieldType.RATING, FieldType.TEXT) } ?: example?.fieldKeys?.firstOrNull())?.first ?: "amount"
    val action = "${BuildConfig.APPLICATION_ID}.action.LOG"
    val intentExample = "Intent action: $action\nextras:\n  type = $key\n  field.$fieldKey = 2\n  tags = morning\n  notes = text\n  external_id = abc-123\n  start = 2026-03-10T09:00:00+01:00\n\nStart it for a result (Tasker: Send Intent, \"Target: Activity\"). The reply holds status, record_id and error."
    val linkExample = "${BuildConfig.DEEP_LINK_SCHEME}://log?type=$key&$fieldKey=2\n${BuildConfig.DEEP_LINK_SCHEME}://start?type=$key\n${BuildConfig.DEEP_LINK_SCHEME}://stop?type=$key\n${BuildConfig.DEEP_LINK_SCHEME}://toggle?type=$key"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.integrations_apps)) {
            if (s.callers.isEmpty()) Text(stringResource(R.string.integrations_no_apps), color = c.muted, fontSize = 13.sp)
            s.callers.forEach { cl ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(cl.packageName, color = c.textStrong, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    OpsButton(stringResource(R.string.integrations_revoke), { vm.revoke(cl.packageName) })
                }
            }
            SwitchLine(stringResource(R.string.integrations_trust), s.trusted) { vm.setTrusted(it) }
            Text(stringResource(R.string.integrations_trust_hint), color = c.muted, fontSize = 11.sp)
            SwitchLine(stringResource(R.string.integrations_pause), s.paused) { vm.setPaused(it) }
            OpsButton(stringResource(R.string.inbox_review), onInbox, Modifier.padding(top = 6.dp))
            OpsButton(stringResource(R.string.ingest_log_open), onLog, Modifier.padding(top = 6.dp))
        }
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.integrations_intent)) { Snippet(context, intentExample) }
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.integrations_links)) {
            Snippet(context, linkExample)
            Text(stringResource(R.string.integrations_links_hint), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.integrations_keys)) {
            s.types.forEach { t ->
                Text(t.definition.key + "  (" + t.definition.name + ")", color = c.textStrong, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                t.fieldKeys.forEach { (k, type) -> Text("   $k : ${type.name.lowercase()}", color = c.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
            }
            Text(stringResource(R.string.integrations_keys_hint), color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.integrations_nfc)) {
            Text(stringResource(R.string.integrations_nfc_text), color = c.text, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Snippet(context: Context, text: String) {
    Text(text, color = Ops.colors.text, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    OpsButton(stringResource(R.string.integrations_copy), {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("example", text))
    }, Modifier.padding(top = 6.dp))
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ops.colors.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
