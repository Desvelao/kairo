package app.event_scope.widget

import android.content.Context
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.AndroidResourceImageProvider
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Button
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import app.event_scope.R
import app.event_scope.core.data.CaptureResult
import app.event_scope.core.model.EventDefinition
import app.event_scope.core.model.EventRecord
import app.event_scope.core.model.SourceKind
import app.event_scope.notify.entry

private val RECORD_ID = ActionParameters.Key<String>("record_id")
private val DEFINITION_ID = ActionParameters.Key<String>("definition_id")

/**
 * Home-screen widget: up to 8 one-tap buttons plus the running timers with Stop. It works without opening the app
 * and writes through the same [app.event_scope.core.data.CaptureService] as everything else. Elapsed time is a
 * chronometer view, so the widget is not redrawn every second.
 */
class QuickLogWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entry = context.entry()
        provideContent {
            // Collected inside the composition: Glance keeps a session alive, so data read once up front would go stale.
            val all by entry.definitions().observeDefinitions(includeArchived = true).collectAsState(emptyList())
            val running by entry.records().observeRunning().collectAsState(emptyList())
            Content(context, all.filter { it.quickLog && !it.archived }.take(MAX_BUTTONS), running.take(MAX_TIMERS), all.associate { it.meta.id to it.name })
        }
    }

    @androidx.compose.runtime.Composable
    private fun Content(context: Context, buttons: List<EventDefinition>, running: List<EventRecord>, names: Map<String, String>) {
        val bg = ColorProvider(day = Color(0xFFF4F5F5), night = Color(0xFF111217))
        val text = ColorProvider(day = Color(0xFF111217), night = Color(0xFFFFFFFF))
        val muted = ColorProvider(day = Color(0xFF5A6068), night = Color(0xFF8E8E98))
        GlanceTheme {
            Column(GlanceModifier.fillMaxSize().background(bg).padding(12.dp)) {
                running.forEach { r ->
                    Row(GlanceModifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(GlanceModifier.defaultWeight()) {
                            Text(names[r.definitionId].orEmpty(), style = TextStyle(color = text, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                            AndroidRemoteViews(chronometer(context, r.startAt))
                        }
                        Button(
                            context.getString(R.string.stop),
                            actionRunCallback<StopAction>(actionParametersOf(RECORD_ID to r.meta.id)),
                        )
                    }
                }
                if (buttons.isEmpty() && running.isEmpty()) {
                    Text(context.getString(R.string.widget_empty), style = TextStyle(color = muted, fontSize = 12.sp))
                }
                buttons.chunked(2).forEach { pair ->
                    Row(GlanceModifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        pair.forEachIndexed { i, d ->
                            Button(
                                d.name,
                                actionRunCallback<LogAction>(actionParametersOf(DEFINITION_ID to d.meta.id)),
                                modifier = GlanceModifier.defaultWeight().padding(end = if (i == 0 && pair.size > 1) 8.dp else 0.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun chronometer(context: Context, startAt: Long): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_chronometer).apply {
            val elapsed = (System.currentTimeMillis() - startAt).coerceAtLeast(0)
            setChronometer(R.id.widget_chronometer, SystemClock.elapsedRealtime() - elapsed, null, true)
        }

    companion object {
        const val MAX_BUTTONS = 8
        const val MAX_TIMERS = 3
    }
}

class QuickLogWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickLogWidget()
}

class LogAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[DEFINITION_ID] ?: return
        // A type whose timer already runs shows its own Stop button, so a second tap here does nothing.
        val result = context.entry().capture().quickLog(id, allowSecond = false, source = SourceKind.WIDGET)
        if (result is CaptureResult.NotQuickLoggable) return
        QuickLogWidget().updateAll(context)
    }
}

class StopAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        parameters[RECORD_ID]?.let { context.entry().capture().stop(it) }
        QuickLogWidget().updateAll(context)
    }
}
