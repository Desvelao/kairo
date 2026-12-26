package app.event_scope.ui

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ComponentName
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import app.event_scope.ui.components.OpsFilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import app.event_scope.core.model.DateRange
import app.event_scope.core.model.SpanUnit
import app.event_scope.notify.CaptureSettings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.event_scope.dashboard.SettingsViewModel
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import app.event_scope.BuildConfig
import app.event_scope.R
import app.event_scope.notify.entry
import app.event_scope.widget.QuickLogWidgetReceiver
import app.event_scope.ui.components.OpsButton
import app.event_scope.ui.components.OpsPanel
import app.event_scope.ui.theme.Ops
import app.event_scope.ui.theme.ThemeMode

/** Settings: one scrollable screen of grouped panels (docs/APP_STANDARDS.md). Changes apply immediately. */
@Composable
fun SettingsScreen(mode: ThemeMode, onMode: (ThemeMode) -> Unit, onIntegrations: () -> Unit) {
    val c = Ops.colors
    val context = LocalContext.current
    val settings = remember { context.entry().captureSettings() }
    var hours by remember { mutableStateOf(settings.stillRunningHours) }
    var about by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BackupSection()

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_home_screen)) {
            Text(stringResource(R.string.settings_widget_text), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
            OpsButton(stringResource(R.string.settings_widget_add), {
                val manager = AppWidgetManager.getInstance(context)
                if (manager.isRequestPinAppWidgetSupported) manager.requestPinAppWidget(ComponentName(context, QuickLogWidgetReceiver::class.java), null, null)
                else Toast.makeText(context, R.string.settings_widget_unsupported, Toast.LENGTH_LONG).show()
            })
        }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_integrations)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onIntegrations), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.integrations_title), color = c.textStrong, fontSize = 14.sp)
                    Text(stringResource(R.string.integrations_subtitle), color = c.muted, fontSize = 12.sp)
                }
            }
        }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_timers)) {
            Text(stringResource(R.string.settings_still_running), color = c.text, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val options = listOf(6, 12, 24)
                options.forEachIndexed { i, h ->
                    SegmentedButton(hours == h, { hours = h; settings.stillRunningHours = h }, SegmentedButtonDefaults.itemShape(i, options.size)) { Text("$h h") }
                }
            }
        }

        DefaultDashboardPanel()

        RangePresetsPanel(settings)

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_section_language)) { LanguageRows() }

        OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_theme)) {
            val labels = mapOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(m == mode, { onMode(m) }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(stringResource(labels.getValue(m))) }
                }
            }
        }

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = { about = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_version, stringResource(R.string.app_name), BuildConfig.VERSION_NAME), color = c.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
    if (about) AboutDialog { about = false }
}

/** Radio rows, one per dashboard; the choice is saved at once and opens first on the next start. */
@Composable
private fun DefaultDashboardPanel(vm: SettingsViewModel = hiltViewModel()) {
    val c = Ops.colors
    val list by vm.all.collectAsState()
    if (list.size < 2) return // nothing to choose from
    OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_default_dashboard)) {
        Text(stringResource(R.string.settings_default_dashboard_hint), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        list.forEach { d ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(selected = d.isDefault, role = Role.RadioButton, onClick = { vm.setDefault(d.meta.id) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(d.name, color = c.textStrong, fontSize = 15.sp, modifier = Modifier.weight(1f))
                RadioButton(selected = d.isDefault, onClick = null)
            }
        }
    }
}

/** System default first, then every shipped language in its own name. The platform remembers the choice. */
@Composable
private fun LanguageRows() {
    val c = Ops.colors
    // Recomposition after a change comes from the activity being recreated by the locale switch.
    val current = AppCompatDelegate.getApplicationLocales()
    val tag = if (current.isEmpty) "" else current[0]?.language.orEmpty()
    val rows = listOf("" to stringResource(R.string.language_system), "en" to stringResource(R.string.language_name_en), "es" to stringResource(R.string.language_name_es))
    Column {
        rows.forEach { (code, name) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    .selectable(selected = tag == code, role = Role.RadioButton, onClick = {
                        AppCompatDelegate.setApplicationLocales(if (code.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(code))
                    }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, color = c.textStrong, fontSize = 15.sp, modifier = Modifier.weight(1f))
                RadioButton(selected = tag == code, onClick = null)
            }
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val noBrowser = stringResource(R.string.about_no_browser)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.app_name), fontSize = 16.sp, color = Ops.colors.textStrong)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), fontSize = 13.sp, color = Ops.colors.text)
                if (BuildConfig.APP_URL.isNotBlank()) Text(BuildConfig.APP_URL, fontSize = 13.sp, color = Ops.colors.link)
            }
        },
        confirmButton = {
            if (BuildConfig.APP_URL.isNotBlank()) TextButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.APP_URL))) }
                    .onFailure { Toast.makeText(context, noBrowser, Toast.LENGTH_SHORT).show() }
                onDismiss()
            }) { Text(stringResource(R.string.about_open)) }
        },
        dismissButton = {
            Row {
                if (BuildConfig.APP_URL.isNotBlank()) TextButton({
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", BuildConfig.APP_URL))
                    onDismiss()
                }) { Text(stringResource(R.string.about_copy)) }
                TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** The presets of the dashboard range selector: remove with the icon, add with a number and a unit. */
@Composable
private fun RangePresetsPanel(settings: CaptureSettings) {
    val c = Ops.colors
    val presets by settings.presetsFlow.collectAsState()
    var adding by remember { mutableStateOf(false) }
    OpsPanel(Modifier.fillMaxWidth(), title = stringResource(R.string.settings_range_presets)) {
        Text(stringResource(R.string.settings_range_presets_hint), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        presets.forEach { p ->
            val label = spanLabel(p)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = c.textStrong, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (presets.size > 1) IconButton({
                    val left = presets - p
                    settings.rangePresets = left
                    if (settings.dashboardRange == p) settings.dashboardRange = left.first()
                }) { Icon(Icons.Default.Delete, stringResource(R.string.settings_range_remove, label), tint = c.muted) }
            }
        }
        OpsButton(stringResource(R.string.settings_range_add), { adding = true })
    }
    if (adding) {
        var amount by remember { mutableStateOf("") }
        var unit by remember { mutableStateOf(SpanUnit.DAYS) }
        val n = amount.toIntOrNull()?.takeIf { it in 1..999 }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.settings_range_add)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        amount, { amount = it.filter(Char::isDigit).take(3) }, singleLine = true, label = { Text(stringResource(R.string.settings_range_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpanUnit.entries.forEach { u ->
                            OpsFilterChip(unit == u, { unit = u }, { Text(stringResource(spanUnitName(u))) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    n?.let { settings.rangePresets = (presets + DateRange.RelativeSpan(it, unit)).sortedBy(::spanMillis) }
                    adding = false
                }, enabled = n != null) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ adding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Approximate length, only to keep the presets sorted from shortest to longest. */
private fun spanMillis(s: DateRange.RelativeSpan): Long = s.amount * when (s.unit) {
    SpanUnit.SECONDS -> 1_000L
    SpanUnit.MINUTES -> 60_000L
    SpanUnit.HOURS -> 3_600_000L
    SpanUnit.DAYS -> 86_400_000L
    SpanUnit.MONTHS -> 30 * 86_400_000L
}
