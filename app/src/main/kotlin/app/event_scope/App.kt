package app.event_scope

import android.app.Application
import app.event_scope.notify.ReminderScheduler
import app.event_scope.notify.TimerNotificationSync
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class App : Application() {
    @Inject lateinit var timerSync: TimerNotificationSync
    @Inject lateinit var reminderScheduler: ReminderScheduler
    @Inject lateinit var shortcuts: app.event_scope.notify.ShortcutSync

    override fun onCreate() {
        super.onCreate()
        // Timer notifications are a view of the database: starting the process (also after a reboot) re-posts them.
        timerSync.start()
        shortcuts.start()
        CoroutineScope(Dispatchers.Default).launch { reminderScheduler.rescheduleAll() }
    }
}
