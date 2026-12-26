package app.event_scope.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.glance.appwidget.updateAll
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.event_scope.MainActivity
import app.event_scope.R
import app.event_scope.core.data.CaptureService
import app.event_scope.core.model.Clock
import app.event_scope.core.model.DateRange
import app.event_scope.core.model.SpanUnit
import app.event_scope.core.model.parseSpan
import app.event_scope.core.model.parseSpans
import app.event_scope.core.model.token
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import app.event_scope.core.model.DefinitionRepository
import app.event_scope.core.model.RecordRepository
import app.event_scope.core.model.ReminderRepository
import app.event_scope.core.model.ReminderSchedule
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Hilt access for receivers, workers and the widget, which Android creates itself. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppEntryPoint {
    fun capture(): CaptureService
    fun definitions(): DefinitionRepository
    fun records(): RecordRepository
    fun reminders(): ReminderRepository
    fun timerSync(): TimerNotificationSync
    fun shortcuts(): ShortcutSync
    fun reminderScheduler(): ReminderScheduler
    fun captureSettings(): CaptureSettings
    fun clock(): Clock
}

fun Context.entry(): AppEntryPoint = EntryPointAccessors.fromApplication(applicationContext, AppEntryPoint::class.java)

/** Device preferences for capture. The "Still running?" limit is configurable (default 12 h). */
@Singleton
class CaptureSettings @Inject constructor(@dagger.hilt.android.qualifiers.ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("capture", Context.MODE_PRIVATE)
    var stillRunningHours: Int
        get() = prefs.getInt("still_running_hours", 12)
        set(v) = prefs.edit().putInt("still_running_hours", v).apply()
    private val presets = MutableStateFlow(loadPresets())
    private val range = MutableStateFlow(loadRange())

    /** Presets offered by the dashboard range selector (never empty). */
    val presetsFlow: StateFlow<List<DateRange.RelativeSpan>> = presets.asStateFlow()
    var rangePresets: List<DateRange.RelativeSpan>
        get() = presets.value
        set(v) {
            val list = v.distinct().ifEmpty { DEFAULT_PRESETS }
            prefs.edit().putString("range_presets", list.joinToString(",") { it.token() }).apply()
            presets.value = list
        }

    /** Range of the dashboard; applies to every widget with a relative range that is not pinned. */
    val rangeFlow: StateFlow<DateRange> = range.asStateFlow()
    var dashboardRange: DateRange
        get() = range.value
        set(v) {
            val s = when (v) {
                is DateRange.Absolute -> "abs:${v.fromMillis}:${v.toMillis}"
                is DateRange.RelativeSpan -> "span:${v.token()}"
                is DateRange.RelativeDays -> "span:${v.days}d"
                DateRange.All -> "span:30d"
            }
            prefs.edit().putString("dashboard_range", s).apply()
            range.value = if (v is DateRange.RelativeDays) DateRange.RelativeSpan(v.days, SpanUnit.DAYS) else if (v == DateRange.All) DEFAULT_RANGE else v
        }

    private fun loadPresets() = parseSpans(prefs.getString("range_presets", "") ?: "").ifEmpty { DEFAULT_PRESETS }

    private fun loadRange(): DateRange {
        val saved = prefs.getString("dashboard_range", null)
        if (saved == null) return DateRange.RelativeSpan(prefs.getInt("dashboard_days", 30), SpanUnit.DAYS) // before presets existed
        if (saved.startsWith("abs:")) {
            val p = saved.split(':')
            val from = p.getOrNull(1)?.toLongOrNull()
            val to = p.getOrNull(2)?.toLongOrNull()
            if (from != null && to != null && to > from) return DateRange.Absolute(from, to)
        }
        return parseSpan(saved.removePrefix("span:")) ?: DEFAULT_RANGE
    }

    private companion object {
        val DEFAULT_PRESETS = listOf(7, 30, 90, 365).map { DateRange.RelativeSpan(it, SpanUnit.DAYS) }
        val DEFAULT_RANGE = DateRange.RelativeSpan(30, SpanUnit.DAYS)
    }
    var askedNotificationPermission: Boolean
        get() = prefs.getBoolean("asked_notifications", false)
        set(v) = prefs.edit().putBoolean("asked_notifications", v).apply()
}

object Channels {
    const val TIMERS = "timers"
    const val REMINDERS = "reminders"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(TIMERS, context.getString(R.string.channel_timers), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT))
    }
}

fun Context.canNotify(): Boolean =
    (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(this).areNotificationsEnabled()

/** Posts a notification only when the permission is granted; a revoked permission never crashes the app. */
@android.annotation.SuppressLint("MissingPermission") // guarded by canNotify() and the SecurityException catch
internal fun Context.postNotification(tag: String?, id: Int, notification: android.app.Notification) {
    if (!canNotify()) return
    try {
        NotificationManagerCompat.from(this).notify(tag, id, notification)
    } catch (_: SecurityException) {
        // permission revoked between the check and the call
    }
}

internal fun openApp(context: Context, request: Int, extras: Intent.() -> Unit = {}): PendingIntent =
    PendingIntent.getActivity(
        context, request, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply(extras),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

internal fun action(context: Context, action: String, request: Int, extras: Intent.() -> Unit): PendingIntent =
    PendingIntent.getBroadcast(
        context, request, Intent(context, ActionReceiver::class.java).setAction(action).apply(extras),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

/**
 * One ongoing notification per running timer, grouped when there are several. The notification is a view of the
 * database, never the source of truth: a timer is just a record with no end. Because this runs from App.onCreate,
 * a reboot (which starts the app process through [BootReceiver]) re-posts them with no foreground service.
 */
@Singleton
class TimerNotificationSync @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val records: RecordRepository,
    private val definitions: DefinitionRepository,
    private val settings: CaptureSettings,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start() {
        if (started) return
        started = true
        Channels.create(context)
        scope.launch { records.observeRunning().collect { render(it) } }
    }

    /** Re-renders from the database now (used by the "Still running?" worker). */
    suspend fun refresh() = render(records.observeRunning().first())

    private suspend fun render(running: List<app.event_scope.core.model.EventRecord>) {
        runCatching { app.event_scope.widget.QuickLogWidget().updateAll(context) } // keep the home-screen widget in step
        val manager = context.getSystemService(NotificationManager::class.java)
        val wanted = running.map { it.meta.id }.toSet()
        manager.activeNotifications.filter { it.tag == TAG && it.id != SUMMARY_ID }.forEach { n ->
            if (n.notification.extras.getString(EXTRA_RECORD) !in wanted) manager.cancel(TAG, n.id)
        }
        if (running.isEmpty()) { manager.cancel(TAG, SUMMARY_ID); return }
        if (!context.canNotify()) return
        val names = definitions.observeDefinitions(true).first().associate { it.meta.id to it.name }
        val limit = TimeUnit.HOURS.toMillis(settings.stillRunningHours.toLong())
        val now = clock.nowMillis()
        for (r in running) {
            val name = names[r.definitionId].orEmpty()
            val elapsed = now - r.startAt
            val still = elapsed >= limit
            val builder = NotificationCompat.Builder(context, Channels.TIMERS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(name)
                .setContentText(context.getString(if (still) R.string.notif_still_running else R.string.notif_running))
                .setUsesChronometer(true).setWhen(r.startAt).setShowWhen(true)
                .setOngoing(true).setOnlyAlertOnce(true).setGroup(GROUP)
                .setContentIntent(openApp(context, r.meta.id.hashCode()))
                .addAction(0, context.getString(R.string.stop), action(context, ActionReceiver.STOP, r.meta.id.hashCode()) { putExtra(ActionReceiver.EXTRA_RECORD, r.meta.id) })
                .addAction(0, context.getString(R.string.notif_open), openApp(context, r.meta.id.hashCode() + 1))
                .addExtras(android.os.Bundle().apply { putString(EXTRA_RECORD, r.meta.id) })
            context.postNotification(TAG, r.meta.id.hashCode().and(0x7fffffff).coerceAtLeast(1), builder.build())
            if (!still) StillRunningWorker.schedule(context, r.meta.id, limit - elapsed)
        }
        if (running.size > 1) {
            context.postNotification(
                TAG, SUMMARY_ID,
                NotificationCompat.Builder(context, Channels.TIMERS).setSmallIcon(R.drawable.ic_notification).setGroup(GROUP).setGroupSummary(true)
                    .setContentTitle(context.getString(R.string.notif_summary, running.size)).setOngoing(true).setOnlyAlertOnce(true)
                    .setContentIntent(openApp(context, SUMMARY_ID)).build(),
            )
        } else manager.cancel(TAG, SUMMARY_ID)
    }

    companion object {
        const val TAG = "timer"
        const val GROUP = "timers"
        const val SUMMARY_ID = 1
        const val EXTRA_RECORD = "record_id"
    }
}

/** Fires when a timer crosses the limit, so the notification asks "Still running?". */
class StillRunningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        applicationContext.entry().timerSync().refresh()
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, recordId: String, delayMillis: Long) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "still-running-$recordId", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<StillRunningWorker>().setInitialDelay(delayMillis.coerceAtLeast(0), TimeUnit.MILLISECONDS).build(),
            )
        }
    }
}

/** Stop on a timer notification, and Log on a reminder. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val entry = context.entry()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    STOP -> intent.getStringExtra(EXTRA_RECORD)?.let { entry.capture().stop(it) }
                    LOG -> intent.getStringExtra(EXTRA_DEFINITION)?.let { id ->
                        entry.capture().quickLog(id)
                        NotificationManagerCompat.from(context).cancel("reminder", intent.getIntExtra(EXTRA_NOTIFICATION, 0)) // posted with a tag, so it needs the tag to be cancelled
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val STOP = "app.event_scope.action.STOP"
        const val LOG = "app.event_scope.action.LOG"
        const val EXTRA_RECORD = "record_id"
        const val EXTRA_DEFINITION = "definition_id"
        const val EXTRA_NOTIFICATION = "notification_id"
    }
}

/** Its only job is to start the app process after a reboot, which re-posts the notifications of running timers. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.entry().timerSync().start()
        CoroutineScope(Dispatchers.Default).launch { context.entry().reminderScheduler().rescheduleAll() }
    }
}

/** Schedules reminders with WorkManager (inexact: no exact-alarm permission, delivery can drift a few minutes). */
@Singleton
class ReminderScheduler @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val reminders: ReminderRepository,
    private val clock: Clock,
) {
    suspend fun schedule(reminderId: String) {
        val r = reminders.get(reminderId) ?: return
        if (!r.active) { cancel(reminderId); return }
        val schedule = ReminderSchedule.fromJson(r.scheduleJson) ?: return
        val at = schedule.nextFire(clock.nowMillis(), ZoneId.systemDefault())
        WorkManager.getInstance(context).enqueueUniqueWork(
            name(reminderId), ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay((at - clock.nowMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putString("id", reminderId).build()).build(),
        )
    }

    fun cancel(reminderId: String) { WorkManager.getInstance(context).cancelUniqueWork(name(reminderId)) }

    suspend fun rescheduleAll() { reminders.observeAll().first().filter { it.active }.forEach { schedule(it.meta.id) } }

    private fun name(id: String) = "reminder-$id"
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entry = applicationContext.entry()
        val id = inputData.getString("id") ?: return Result.success()
        val reminder = entry.reminders().get(id) ?: return Result.success()
        if (!reminder.active) return Result.success()
        val schedule = ReminderSchedule.fromJson(reminder.scheduleJson) ?: return Result.success()
        val def = entry.definitions().getDefinition(reminder.definitionId)
        if (def != null && !def.archived && shouldNotify(entry, schedule, def.meta.id)) post(def.meta.id, def.name, def.quickLog)
        entry.reminderScheduler().schedule(id) // always plan the next one
        return Result.success()
    }

    private suspend fun shouldNotify(entry: AppEntryPoint, s: ReminderSchedule, definitionId: String): Boolean {
        if (s.kind == ReminderSchedule.Kind.AT_TIME) return true
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(entry.clock().nowMillis()).atZone(zone).toLocalDate()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return entry.records().countInRange(definitionId, from, to) == 0
    }

    private fun post(definitionId: String, name: String, quick: Boolean) {
        val context = applicationContext
        if (!context.canNotify()) return
        Channels.create(context)
        val notificationId = definitionId.hashCode().and(0x7fffffff).coerceAtLeast(2)
        val b = NotificationCompat.Builder(context, Channels.REMINDERS)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(name).setContentText(context.getString(R.string.notif_reminder_text))
            .setAutoCancel(true).setContentIntent(openApp(context, notificationId) { putExtra(EXTRA_FORM, definitionId) })
        if (quick) b.addAction(
            0, context.getString(R.string.notif_log),
            action(context, ActionReceiver.LOG, notificationId) {
                putExtra(ActionReceiver.EXTRA_DEFINITION, definitionId); putExtra(ActionReceiver.EXTRA_NOTIFICATION, notificationId)
            },
        )
        context.postNotification("reminder", notificationId, b.build())
    }

    companion object { const val EXTRA_FORM = "open_form" }
}
