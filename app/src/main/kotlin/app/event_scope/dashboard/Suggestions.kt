package app.event_scope.dashboard

import android.content.Context
import app.event_scope.R
import app.event_scope.core.model.*

/** Localised title for a ready-made widget. */
fun suggestionTitle(context: Context, s: SuggestedWidgets.Suggestion, name: String): String = when (s.kind) {
    SuggestedWidgets.Kind.EVENTS_PER_DAY -> context.getString(R.string.sugg_events_per_day, name)
    SuggestedWidgets.Kind.TOTAL_THIS_MONTH -> context.getString(R.string.sugg_total_month, name)
    SuggestedWidgets.Kind.TOTAL_PER_WEEK -> context.getString(R.string.sugg_total_per_week, name)
    SuggestedWidgets.Kind.AVERAGE_DURATION -> context.getString(R.string.sugg_average_duration, name)
    SuggestedWidgets.Kind.AVERAGE_BY_DAY -> context.getString(R.string.sugg_average_by_day, name, s.fieldName.orEmpty())
    SuggestedWidgets.Kind.TOTAL_BY_WEEK -> context.getString(R.string.sugg_total_by_week, name, s.fieldName.orEmpty())
}

/** Adds the chosen suggestions to the default dashboard (KPIs small, charts medium). */
suspend fun DashboardRepository.addSuggestions(
    context: Context, ids: IdGenerator, clock: Clock, deviceId: String, definitionName: String, list: List<SuggestedWidgets.Suggestion>,
) {
    if (list.isEmpty()) return
    val dash = ensureDefault()
    val now = clock.nowMillis()
    list.forEach { s ->
        saveWidget(
            Widget(
                SyncMeta(ids.newId(), now, now, null, deviceId), dash.meta.id, suggestionTitle(context, s, definitionName), s.viz, s.query,
                Appearance().toJson(), if (s.viz == VizType.KPI) WidgetSize.S else WidgetSize.M,
            ),
        )
    }
}
