package app.event_scope.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardsTest {
    private fun query(vararg measures: Measure, by: List<Dimension> = emptyList()) =
        AnalyticsQuery(sources = listOf("d"), range = DateRange.RelativeDays(30), measures = measures.toList(), groupBy = by)

    private val count = Measure(ValueRef.Records, Aggregation.COUNT)
    private val day = Dimension.Time(TimeBucket.DAY)

    @Test fun queryJsonRoundTripsAndBadJsonIsNull() {
        val q = query(count, by = listOf(day))
        assertEquals(q, QueryCodec.decode(QueryCodec.encode(q)))
        assertNull(QueryCodec.decode("{not json"))
        assertNull(QueryCodec.decode(QueryCodec.encode(q).replace("\"schemaVersion\":1", "\"schemaVersion\":99")))
    }

    @Test fun appearanceDefaultsOnBadJson() {
        assertEquals(Appearance(), Appearance.fromJson("???"))
        val a = Appearance(goalId = "g", pinRange = true, target = 2.5)
        assertEquals(a, Appearance.fromJson(a.toJson()))
    }

    @Test fun vizRulesOfferOnlyFittingTypes() {
        assertEquals(setOf(VizType.KPI, VizType.GAUGE, VizType.TABLE), VizRules.allowed(query(count)).toSet())
        assertEquals(setOf(VizType.LINE, VizType.BAR, VizType.TABLE), VizRules.allowed(query(count, by = listOf(day))).toSet())
        val byOption = query(count, by = listOf(Dimension.SelectOption("f")))
        assertEquals(setOf(VizType.BAR, VizType.PIE, VizType.TABLE), VizRules.allowed(byOption).toSet())
        val three = query(count, count, count, by = listOf(day))
        assertEquals(setOf(VizType.LINE, VizType.TABLE), VizRules.allowed(three).toSet())
        assertTrue(VizType.GOAL_RING !in VizRules.allowed(query(count)))
    }

    @Test fun twoGroupBysOfferStackedBarAndHeatmapButNotLineOrPie() {
        val q = query(count, by = listOf(Dimension.Weekday, Dimension.HourOfDay))
        assertEquals(setOf(VizType.BAR, VizType.HEATMAP, VizType.TABLE), VizRules.allowed(q).toSet())
        assertTrue(VizType.HEATMAP !in VizRules.allowed(query(count, by = listOf(day))))
    }

    @Test fun thresholdLevelsFollowTheDirection() {
        assertNull(thresholdLevel(5.0, null, null, true))
        assertNull(thresholdLevel(null, 3.0, 5.0, true))
        assertEquals(Level.OK, thresholdLevel(2.0, 3.0, 5.0, true))
        assertEquals(Level.WARN, thresholdLevel(3.0, 3.0, 5.0, true))
        assertEquals(Level.BAD, thresholdLevel(5.0, 3.0, 5.0, true))
        // low is bad: sleep hours
        assertEquals(Level.OK, thresholdLevel(8.0, 7.0, 5.0, false))
        assertEquals(Level.WARN, thresholdLevel(6.5, 7.0, 5.0, false))
        assertEquals(Level.BAD, thresholdLevel(4.0, 7.0, 5.0, false))
        // one threshold alone is enough
        assertEquals(Level.BAD, thresholdLevel(9.0, null, 8.0, true))
        assertEquals(Level.OK, Appearance(warnAt = 3.0).levelOf(1.0))
    }

    @Test fun appearanceKeepsNewOptionsAndReadsOldJson() {
        val a = Appearance(warnAt = 1.0, badAt = 2.0, higherIsWorse = false, donut = true, gaugeMax = 10.0, compareLine = true)
        assertEquals(a, Appearance.fromJson(a.toJson()))
        assertEquals(Appearance(pinRange = true), Appearance.fromJson("""{"pinRange":true}"""))
    }

    @Test fun dashboardFiltersNarrowAQueryAndRoundTrip() {
        val base = query(count)
        assertEquals(base, DashboardFilters().apply(base))
        val f = DashboardFilters(categories = setOf("health"), tags = setOf("t1"))
        val q = f.apply(base)
        assertEquals(
            FilterNode.And(listOf(
                FilterNode.Condition(FilterTarget.Category, FilterOp.IN, listOf("health")),
                FilterNode.Condition(FilterTarget.Tag, FilterOp.IN, listOf("t1")),
            )),
            q.filter,
        )
        // an existing filter is kept, not replaced
        val own = FilterNode.Condition(FilterTarget.Status, FilterOp.EQ, listOf("COMPLETED"))
        assertEquals(own, (f.apply(base.copy(filter = own)).filter as FilterNode.And).children.first())
        assertEquals(f, DashboardFilters.fromJson(f.toJson()))
        assertEquals(DashboardFilters(), DashboardFilters.fromJson("???"))
        assertEquals(3, DashboardFilters(setOf("a"), setOf("b"), setOf("c")).count)
    }

    @Test fun typeFilterKeepsMatchingSourcesAndEmptiesTheRest() {
        val two = query(count).copy(sources = listOf("a", "b"))
        assertEquals(listOf("b"), DashboardFilters(types = setOf("b")).apply(two).sources)
        // a widget that reads none of the chosen types matches nothing instead of being left unfiltered
        val none = DashboardFilters(types = setOf("z")).apply(two)
        assertEquals(listOf("a", "b"), none.sources)
        assertEquals(FilterNode.And(listOf(FilterNode.Or(emptyList()))), none.filter)
    }

    @Test fun suggestionsFollowModeAndFields() {
        val point = SuggestedWidgets.forDefinition(def(EventMode.POINT), emptyList())
        assertEquals(listOf(SuggestedWidgets.Kind.EVENTS_PER_DAY, SuggestedWidgets.Kind.TOTAL_THIS_MONTH), point.map { it.kind })
        val duration = SuggestedWidgets.forDefinition(def(EventMode.DURATION), listOf(field("q", FieldType.RATING)))
        assertEquals(
            listOf(SuggestedWidgets.Kind.TOTAL_PER_WEEK, SuggestedWidgets.Kind.AVERAGE_DURATION, SuggestedWidgets.Kind.AVERAGE_BY_DAY),
            duration.map { it.kind },
        )
        assertTrue(duration.all { VizRules.accepts(it.viz, it.query) })
        val number = SuggestedWidgets.forDefinition(def(EventMode.POINT), listOf(field("n", FieldType.NUMBER)))
        assertTrue(number.any { it.kind == SuggestedWidgets.Kind.TOTAL_BY_WEEK })
        // an archived rating field is not suggested
        assertTrue(SuggestedWidgets.forDefinition(def(EventMode.POINT), listOf(field("q", FieldType.RATING, archived = true))).none { it.kind == SuggestedWidgets.Kind.AVERAGE_BY_DAY })
    }

    @Test fun savedSearchRoundTripsAndBadJsonIsNoFilter() {
        val f = SavedSearch(text = "run", types = setOf("a"), tags = setOf("t"), rangeDays = 7, status = RecordStatus.RUNNING, sort = RecordSort.OLDEST)
        assertEquals(f, SavedSearch.fromJson(f.toJson()))
        assertEquals(SavedSearch(), SavedSearch.fromJson("???"))
        // a value written by a newer app falls back to the default instead of losing the whole search
        assertEquals(SavedSearch(text = "x"), SavedSearch.fromJson("""{"text":"x","sort":"SOMETHING_NEW"}"""))
    }
}
