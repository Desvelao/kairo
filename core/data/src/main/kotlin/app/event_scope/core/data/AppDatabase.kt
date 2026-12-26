package app.event_scope.core.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        CategoryEntity::class, EventDefinitionEntity::class, FieldDefinitionEntity::class, FieldOptionEntity::class,
        EventRecordEntity::class, FieldValueEntity::class, TagEntity::class, RecordTagEntity::class, GoalEntity::class,
        ReminderEntity::class, DashboardEntity::class, WidgetEntity::class, AppSettingEntity::class,
        IngestSourceEntity::class, ApiCallerEntity::class, IngestLogEntity::class, SavedFilterEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun definitionDao(): DefinitionDao
    abstract fun recordDao(): RecordDao
    abstract fun miscDao(): MiscDao

    companion object {
        const val NAME = "app.db"

        /** Every schema change adds its [Migration] here (never a destructive fallback) and a case in `MigrationTest`. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}

/** Goals belong to one dashboard; goals that existed before go to the default dashboard. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `goal` ADD COLUMN `dashboardId` TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_goal_dashboardId` ON `goal` (`dashboardId`)")
        db.execSQL(
            "UPDATE `goal` SET `dashboardId` = COALESCE((SELECT `id` FROM `dashboard` WHERE `isDefault` = 1 AND `deletedAt` IS NULL LIMIT 1), '')",
        )
    }
}

/** Saved Events-list searches. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_filter` (`id` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "`deletedAt` INTEGER, `deviceId` TEXT NOT NULL, `name` TEXT NOT NULL, `filterJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
    }
}
