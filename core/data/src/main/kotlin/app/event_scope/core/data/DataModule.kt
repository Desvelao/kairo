package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import app.event_scope.core.analytics.AnalyticsEngine
import app.event_scope.core.analytics.AnalyticsEngineImpl
import app.event_scope.core.analytics.DrillDown
import app.event_scope.core.analytics.GoalEvaluator
import app.event_scope.core.analytics.RecordSource
import app.event_scope.core.backup.BackupStore
import app.event_scope.core.model.Clock
import app.event_scope.core.model.DashboardRepository
import app.event_scope.core.model.DefinitionRepository
import app.event_scope.core.model.GoalRepository
import app.event_scope.core.model.SavedFilterRepository
import app.event_scope.core.model.IngestRepository
import app.event_scope.core.model.IdGenerator
import app.event_scope.core.model.RecordRepository
import app.event_scope.core.model.ReminderRepository
import app.event_scope.core.model.TagRepository
import app.event_scope.core.model.UuidV7Generator
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataProvidesModule {
    /** No destructive fallback: every schema change ships a real Migration. */
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).addMigrations(*AppDatabase.MIGRATIONS).build()

    @Provides @Singleton fun clock(): Clock = Clock { System.currentTimeMillis() }

    @Provides @Singleton fun engineImpl(source: RecordSource, clock: Clock): AnalyticsEngineImpl = AnalyticsEngineImpl(source, clock)

    @Provides fun engine(impl: AnalyticsEngineImpl): AnalyticsEngine = impl

    @Provides fun drillDown(impl: AnalyticsEngineImpl): DrillDown = impl

    @Provides @Singleton fun goalEvaluator(engine: AnalyticsEngineImpl, clock: Clock): GoalEvaluator = GoalEvaluator(engine, clock)

    @Provides @Singleton fun ids(clock: Clock): IdGenerator = UuidV7Generator(clock)

    @Provides @Singleton
    fun deviceId(@ApplicationContext context: Context, ids: IdGenerator): DeviceId {
        val prefs = context.getSharedPreferences("device", Context.MODE_PRIVATE)
        val id = prefs.getString("id", null) ?: ids.newId().also { prefs.edit().putString("id", it).apply() }
        return DeviceId(id)
    }

}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindsModule {
    @Binds abstract fun definitions(impl: RoomDefinitionRepository): DefinitionRepository
    @Binds abstract fun backupStore(impl: RoomBackupStore): BackupStore
    @Binds abstract fun recordSource(impl: RoomRecordSource): RecordSource
    @Binds abstract fun ingestRepo(impl: RoomIngestRepository): IngestRepository
    @Binds abstract fun dashboards(impl: RoomDashboardRepository): DashboardRepository
    @Binds abstract fun goals(impl: RoomGoalRepository): GoalRepository
    @Binds abstract fun savedFilters(impl: RoomSavedFilterRepository): SavedFilterRepository
    @Binds abstract fun tags(impl: RoomTagRepository): TagRepository
    @Binds abstract fun reminders(impl: RoomReminderRepository): ReminderRepository
    @Binds abstract fun records(impl: RoomRecordRepository): RecordRepository
}
