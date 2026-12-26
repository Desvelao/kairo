package app.event_scope.notify

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.event_scope.BuildConfig
import app.event_scope.IngestActivity
import app.event_scope.IngestViewModel
import app.event_scope.R
import app.event_scope.core.model.DefinitionRepository
import app.event_scope.core.model.EventMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Long-press the launcher icon to log one of the first four one-tap types. Rebuilt whenever the types change. */
@Singleton
class ShortcutSync @Inject constructor(@ApplicationContext private val context: Context, private val definitions: DefinitionRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            definitions.observeDefinitions(false).collect { list ->
                val shortcuts = list.filter { it.quickLog }.take(MAX).map { d ->
                    // a duration type toggles (start, or stop if running); a point type logs
                    val host = if (d.mode == EventMode.DURATION) "toggle" else "log"
                    val intent = Intent(context, IngestActivity::class.java).setAction(Intent.ACTION_VIEW)
                        .setData(Uri.parse("${BuildConfig.DEEP_LINK_SCHEME}://$host?type=${Uri.encode(d.key)}"))
                        .putExtra(IngestViewModel.EXTRA_SOURCE, "shortcut")
                    ShortcutInfoCompat.Builder(context, "log-${d.meta.id}").setShortLabel(d.name).setLongLabel(d.name)
                        .setIcon(IconCompat.createWithResource(context, R.drawable.ic_notification)).setIntent(intent).build()
                }
                runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
            }
        }
    }

    private companion object { const val MAX = 4 }
}
