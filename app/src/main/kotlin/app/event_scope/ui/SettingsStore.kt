package app.event_scope.ui

import android.content.Context
import app.event_scope.ui.theme.ThemeMode

/** Persists UI preferences that are needed before the database is open. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(prefs.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.SYSTEM)
        set(v) = prefs.edit().putString("theme", v.name).apply()
}
