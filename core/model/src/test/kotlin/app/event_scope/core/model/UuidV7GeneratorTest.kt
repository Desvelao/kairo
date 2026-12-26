package app.event_scope.core.model

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UuidV7GeneratorTest {
    @Test fun formatVersionVariantAndTimestamp() {
        val id = UuidV7Generator({ 0x0123_4567_89ABL }, Random(1)).newId()
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(id), id)
        assertEquals("01234567-89ab", id.substring(0, 13))
    }

    @Test fun idsSortByTime() {
        var t = 1000L
        val g = UuidV7Generator({ t }, Random(2))
        val a = g.newId(); t = 2000; val b = g.newId()
        assertTrue(a < b)
    }
}
