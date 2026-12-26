package app.event_scope.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.event_scope.core.analytics.AnalyticsEngineImpl
import app.event_scope.core.analytics.GoalEvaluator
import app.event_scope.core.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class DashboardRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var dash: RoomDashboardRepository
    private lateinit var goals: RoomGoalRepository
    private lateinit var defs: RoomDefinitionRepository
    private lateinit var recs: RoomRecordRepository
    private var now = 1_800_000_000_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val clock = Clock { now++ }
        val ids = UuidV7Generator(clock, Random(5))
        dash = RoomDashboardRepository(db, ids, clock, DeviceId("dev"))
        goals = RoomGoalRepository(db, clock)
        defs = RoomDefinitionRepository(db, ids, clock)
        recs = RoomRecordRepository(db, ids, clock, DeviceId("dev"))
    }

    @After fun tearDown() = db.close()

    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private val query = AnalyticsQuery(sources = listOf("d"), range = DateRange.RelativeDays(30), measures = listOf(Measure(ValueRef.Records, Aggregation.COUNT, "n")))

    private fun widget(id: String, d: Dashboard) = Widget(meta(id), d.meta.id, "Title $id", VizType.KPI, query, Appearance(compare = false).toJson(), WidgetSize.M)

    @Test fun defaultDashboardIsCreatedOnceAndWidgetsKeepOrder() = runBlocking {
        val d = dash.ensureDefault()
        assertEquals(d.meta.id, dash.ensureDefault().meta.id)
        listOf("a", "b", "c").forEach { dash.saveWidget(widget(it, d)) }
        assertEquals(listOf("a", "b", "c"), dash.observeDefault().first()!!.widgets.map { it.meta.id })
        dash.setOrder(listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), dash.observeDefault().first()!!.widgets.map { it.meta.id })
        dash.deleteWidget("a")
        assertEquals(listOf("c", "b"), dash.observeDefault().first()!!.widgets.map { it.meta.id })
    }

    @Test fun dashboardFiltersArePerDashboardAndSurviveReading() = runBlocking {
        val main = dash.ensureDefault()
        val other = dash.create("Other")
        val f = DashboardFilters(categories = setOf("c1"), tags = setOf("t1", "t2"))
        dash.setFilters(main.meta.id, f)
        assertEquals(f, DashboardFilters.fromJson(dash.observe(main.meta.id).first()!!.dashboard.filtersJson))
        assertTrue(DashboardFilters.fromJson(dash.observe(other.meta.id).first()!!.dashboard.filtersJson).isEmpty)
        dash.setFilters(main.meta.id, DashboardFilters())
        assertTrue(DashboardFilters.fromJson(dash.observe(main.meta.id).first()!!.dashboard.filtersJson).isEmpty)
    }

    @Test fun savedSearchesAreListedByNameAndSoftDeleted() = runBlocking {
        val saved = RoomSavedFilterRepository(db, UuidV7Generator(Clock { now++ }, Random(9)), Clock { now++ }, DeviceId("dev"))
        val b = saved.save("  Beta ", SavedSearch(text = "b").toJson())
        saved.save("alpha", SavedSearch(rangeDays = 7).toJson())
        assertEquals(listOf("alpha", "Beta"), saved.observeAll().first().map { it.name })
        assertEquals("b", SavedSearch.fromJson(saved.observeAll().first().last().filterJson).text)
        saved.delete(b.meta.id)
        assertEquals(listOf("alpha"), saved.observeAll().first().map { it.name })
    }

    @Test fun goalsBelongToOneDashboardAndGoWithIt() = runBlocking {
        val main = dash.ensureDefault()
        val other = dash.create("Other")
        val all = dash.observeAll().first()
        fun goal(id: String, dashboardId: String) = Goal(meta(id), id, query, Period.DAY, Comparator.AT_LEAST, 1.0, "2026-12-01", dashboardId)
        goals.save(goal("a", main.meta.id)); goals.save(goal("b", other.meta.id)); goals.save(goal("orphan", ""))
        suspend fun shown(d: Dashboard) = goals.observeAll().first().filter { it.belongsTo(d, all) }.map { it.meta.id }.sorted()
        assertEquals(listOf("a", "orphan"), shown(main))
        assertEquals(listOf("b"), shown(other))
        assertTrue(dash.delete(other.meta.id))
        assertEquals(listOf("a", "orphan"), goals.observeAll().first().map { it.meta.id }.sorted())
    }

    @Test fun widgetKeepsQueryAndAppearanceAndEditsKeepPosition() = runBlocking {
        val d = dash.ensureDefault()
        dash.saveWidget(widget("a", d)); dash.saveWidget(widget("b", d))
        dash.saveWidget(widget("a", d).copy(title = "Renamed", size = WidgetSize.L))
        val w = dash.observeDefault().first()!!.widgets
        assertEquals(listOf("a", "b"), w.map { it.meta.id })
        assertEquals("Renamed", w[0].title)
        assertEquals(WidgetSize.L, w[0].size)
        assertEquals(query, w[0].query)
        assertEquals(false, Appearance.fromJson(w[0].appearanceJson).compare)
    }

    @Test fun unreadableWidgetQueryBecomesTheBrokenQuery() = runBlocking {
        val d = dash.ensureDefault()
        dash.saveWidget(widget("a", d))
        db.openHelper.writableDatabase.execSQL("UPDATE widget SET queryJson = 'garbage' WHERE id = 'a'")
        val w = dash.getWidget("a")!!
        assertTrue(w.query.sources.isEmpty())
    }

    @Test fun goalRoundTripsAndEvaluatesAgainstRealRecords() = runBlocking {
        defs.saveDefinition(EventDefinition(meta("d"), null, "coffee", "Coffee", mode = EventMode.POINT), emptyList(), emptyList())
        val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        listOf(0L, 1L).forEach { back ->
            val at = today.minusDays(back).atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            recs.save(EventRecord(meta("r$back"), "d", at, null, java.time.ZoneId.systemDefault().id))
        }
        val goal = Goal(meta("g"), "Coffee daily", query.copy(range = DateRange.All), Period.DAY, Comparator.AT_LEAST, 1.0, today.minusDays(3).toString(), "dash")
        goals.save(goal)
        assertEquals(goal.name, goals.get("g")!!.name)
        val engine = AnalyticsEngineImpl(RoomRecordSource(db), Clock { now })
        val status = GoalEvaluator(engine, Clock { now }).evaluate(goals.get("g")!!)
        assertNotNull(status.current)
        assertTrue(status.current!!.met) // today's coffee
        assertEquals(listOf(false, false, true), status.history.map { it.met }) // 3 days ago no, 2 days ago no, yesterday yes
        assertEquals(2, status.currentStreak)
        goals.delete("g")
        assertEquals(0, goals.observeAll().first().size)
    }

    @Test fun lastChangeMovesWhenARecordIsSavedOrDeleted() = runBlocking {
        defs.saveDefinition(EventDefinition(meta("d"), null, "coffee", "Coffee", mode = EventMode.POINT), emptyList(), emptyList())
        val before = recs.observeLastChange().first()
        recs.save(EventRecord(meta("r"), "d", now, null, "UTC"))
        val saved = recs.observeLastChange().first()
        assertTrue(saved > before)
        recs.delete("r")
        assertTrue(recs.observeLastChange().first() > saved)
    }

    @Test fun multipleDashboardsKeepExactlyOneDefault() = runBlocking {
        val main = dash.ensureDefault()
        val second = dash.create("Work")
        assertTrue(dash.observeAll().first().single { it.meta.id == main.meta.id }.isDefault)
        assertTrue(!dash.observeAll().first().single { it.meta.id == second.meta.id }.isDefault)

        dash.setDefault(second.meta.id)
        val all = dash.observeAll().first()
        assertEquals(listOf(second.meta.id), all.filter { it.isDefault }.map { it.meta.id })
        assertEquals(second.meta.id, all.first().meta.id) // default first
    }

    @Test fun deletingTheDefaultPromotesAnotherAndLastOneIsKept() = runBlocking {
        val main = dash.ensureDefault()
        val second = dash.create("Work")
        assertTrue(dash.delete(main.meta.id))
        val left = dash.observeAll().first()
        assertEquals(listOf(second.meta.id), left.map { it.meta.id })
        assertTrue(left.single().isDefault)
        assertTrue(!dash.delete(second.meta.id)) // never the last one
        assertEquals(1, dash.observeAll().first().size)
    }
}
