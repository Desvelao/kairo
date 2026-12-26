package app.event_scope.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every schema version must open and migrate to the current one without losing rows. While the schema is at version 1
 * this checks the exported v1 schema against the entities and keeps the harness ready: when `AppDatabase.version`
 * is bumped, add the `Migration` to `AppDatabase.MIGRATIONS` and a case here that seeds rows at the old version.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val name = "migration-test"

    @Test fun version1KeepsItsRowsThroughEveryMigration() {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO app_setting (id, createdAt, updatedAt, deletedAt, deviceId, `key`, value) " +
                    "VALUES ('s1', 1, 1, NULL, 'dev', 'k', 'v')",
            )
            close()
        }
        val latest = helper.runMigrationsAndValidate(name, CURRENT_VERSION, true, *AppDatabase.MIGRATIONS)
        latest.query("SELECT value FROM app_setting WHERE id = 's1'").use {
            it.moveToFirst()
            assertEquals("v", it.getString(0))
        }
    }

    @Test fun goalsMoveToTheDefaultDashboardInVersion2() {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO dashboard (id, createdAt, updatedAt, deletedAt, deviceId, name, isDefault, layoutJson, filtersJson) " +
                    "VALUES ('main', 1, 1, NULL, 'dev', 'Main', 1, '{}', '{}')",
            )
            execSQL(
                "INSERT INTO goal (id, createdAt, updatedAt, deletedAt, deviceId, name, queryJson, period, comparator, target, startDate, active) " +
                    "VALUES ('g1', 1, 1, NULL, 'dev', 'Goal', '{}', 'WEEK', 'AT_LEAST', 3.0, '2026-12-01', 1)",
            )
            close()
        }
        val latest = helper.runMigrationsAndValidate(name, CURRENT_VERSION, true, *AppDatabase.MIGRATIONS)
        latest.query("SELECT dashboardId FROM goal WHERE id = 'g1'").use {
            it.moveToFirst()
            assertEquals("main", it.getString(0))
        }
    }

    @Test fun savedFiltersTableIsAddedInVersion3AndKeepsOlderRows() {
        helper.createDatabase(name, 2).apply {
            execSQL(
                "INSERT INTO app_setting (id, createdAt, updatedAt, deletedAt, deviceId, `key`, value) " +
                    "VALUES ('s1', 1, 1, NULL, 'dev', 'k', 'v')",
            )
            close()
        }
        val latest = helper.runMigrationsAndValidate(name, CURRENT_VERSION, true, *AppDatabase.MIGRATIONS)
        latest.execSQL("INSERT INTO saved_filter (id, createdAt, updatedAt, deletedAt, deviceId, name, filterJson) VALUES ('f1', 1, 1, NULL, 'dev', 'Runs', '{}')")
        latest.query("SELECT name FROM saved_filter WHERE id = 'f1'").use {
            it.moveToFirst()
            assertEquals("Runs", it.getString(0))
        }
        latest.query("SELECT value FROM app_setting WHERE id = 's1'").use {
            it.moveToFirst()
            assertEquals("v", it.getString(0))
        }
    }

    @Test fun everyVersionHasAPathToTheCurrentOne() {
        // MIGRATIONS must chain 1 -> CURRENT_VERSION with no gap.
        var v = 1
        for (m in AppDatabase.MIGRATIONS.sortedBy { it.startVersion }) {
            assertEquals("gap before migration ${m.startVersion}->${m.endVersion}", v, m.startVersion)
            v = m.endVersion
        }
        assertEquals(CURRENT_VERSION, v)
    }

    private companion object {
        /** Keep in step with `@Database(version = ...)`. */
        const val CURRENT_VERSION = 3
    }
}
