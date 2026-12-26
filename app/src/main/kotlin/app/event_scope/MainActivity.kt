package app.event_scope

import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.event_scope.ui.AppScaffold
import app.event_scope.ui.SettingsStore
import app.event_scope.ui.theme.AppTheme
import app.event_scope.ui.theme.isDark
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private companion object {
        // Behind the navigation buttons on Android 8 to 9; the same values enableEdgeToEdge uses by default.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }

    /** Set when a reminder notification is tapped: open that type's form. */
    private val openForm = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openForm.value = intent.getStringExtra(app.event_scope.notify.ReminderWorker.EXTRA_FORM)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = SettingsStore(this)
        openForm.value = intent.getStringExtra(app.event_scope.notify.ReminderWorker.EXTRA_FORM)
        setContent {
            var mode by remember { mutableStateOf(store.themeMode) }
            val dark = mode.isDark()
            // The system bar icons follow the app theme, which can differ from the device's.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
            }
            AppTheme(mode) {
                // The surface fills the whole window (including behind the system bars); only its content is inset.
                Surface(Modifier.fillMaxSize()) {
                    AppScaffold(mode, onThemeMode = { mode = it; store.themeMode = it }, openForm = openForm.value, onFormOpened = { openForm.value = null })
                }
            }
        }
    }
}
