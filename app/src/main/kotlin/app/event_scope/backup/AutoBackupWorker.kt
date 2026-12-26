package app.event_scope.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Runs the scheduled backup. Hilt reaches it through an entry point, so no extra worker-factory setup is needed. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Entry { fun manager(): BackupManager }

    override suspend fun doWork(): Result = try {
        EntryPointAccessors.fromApplication(applicationContext, Entry::class.java).manager().runAutomatic()
        Result.success()
    } catch (e: Exception) {
        Result.failure() // the reason is stored in the settings and shown to the user; the next period tries again
    }
}

object BackupScheduler {
    private const val NAME = "auto-backup"

    /** Daily or weekly, only while the device is idle and charging, so it never competes with the user. */
    fun apply(context: Context, schedule: BackupSchedule) {
        val work = WorkManager.getInstance(context)
        if (schedule == BackupSchedule.OFF) {
            work.cancelUniqueWork(NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(schedule.days, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresDeviceIdle(true).setRequiresCharging(true).build())
            .build()
        work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
