package app.event_scope.core.analytics

import kotlin.test.Test
import kotlin.test.assertEquals

class KeyOrderTest {
    /** Heatmap columns arrive in the order the rows first use them, such as 08, 11, 15, 09. */
    @Test fun hoursSortByTimeOfDay() =
        assertEquals(listOf("08", "09", "10", "11", "15"), listOf("08", "11", "15", "09", "10").sortedWith(KeyOrder))

    @Test fun numbersSortNumericallyWithNoneLast() =
        assertEquals(listOf("5", "10", "100", "(none)"), listOf("(none)", "100", "5", "10").sortedWith(KeyOrder))

    @Test fun datesSortAsText() =
        assertEquals(listOf("2026-W09", "2026-W10"), listOf("2026-W10", "2026-W09").sortedWith(KeyOrder))
}
