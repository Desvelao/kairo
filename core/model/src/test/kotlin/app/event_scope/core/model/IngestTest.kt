package app.event_scope.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IngestTest {
    private val cardio = FieldOption(meta("o-c"), "k", "Cardio")
    private val strength = FieldOption(meta("o-s"), "k", "Strength")
    private fun parse(type: FieldType, text: String, options: List<FieldOption> = listOf(cardio, strength)) =
        FieldParser.parse(field("k", type, config = FieldConfig(scale = 5)), options, text)

    @Test fun numbersAcceptACommaAndRejectGarbage() {
        assertEquals(listOf(FieldValue("k", num = 2.5)), parse(FieldType.NUMBER, " 2,5 "))
        assertEquals("bad_value", assertFailsWith<FieldParser.Failure> { parse(FieldType.NUMBER, "abc") }.code)
        assertEquals("bad_value", assertFailsWith<FieldParser.Failure> { parse(FieldType.NUMBER, "NaN") }.code)
    }

    @Test fun booleansAcceptCommonWords() {
        listOf("true", "YES", "1", "on").forEach { assertEquals(true, parse(FieldType.BOOLEAN, it).single().bool) }
        listOf("false", "No", "0", "off").forEach { assertEquals(false, parse(FieldType.BOOLEAN, it).single().bool) }
        assertFailsWith<FieldParser.Failure> { parse(FieldType.BOOLEAN, "maybe") }
    }

    @Test fun optionsMatchByLabelIgnoringCaseOrByStableId() {
        assertEquals(listOf(FieldValue("k", optionId = "o-c")), parse(FieldType.SINGLE_SELECT, "cardio"))
        assertEquals(listOf(FieldValue("k", optionId = "o-s")), parse(FieldType.SINGLE_SELECT, "o-s"))
        assertEquals("unknown_option", assertFailsWith<FieldParser.Failure> { parse(FieldType.SINGLE_SELECT, "swim") }.code)
    }

    @Test fun multiSelectSplitsOnCommasAndDedupes() {
        assertEquals(setOf("o-c", "o-s"), parse(FieldType.MULTI_SELECT, "Cardio, strength; cardio").map { it.optionId }.toSet())
    }

    @Test fun isoTimesKeepTheZoneWhenTheSenderGivesOne() {
        assertEquals(1773133200000, IsoTimes.parse("2026-03-10T09:00:00Z")!!.millis)
        assertEquals("UTC", IsoTimes.parse("2026-03-10T09:00:00Z")!!.zone)
        assertEquals("Europe/Madrid", IsoTimes.parse("2026-03-10T10:00:00+01:00[Europe/Madrid]")!!.zone)
        assertNull(IsoTimes.parse("2026-03-10T10:00:00+01:00")!!.zone) // an offset is not a zone
        assertNull(IsoTimes.parse("2026-03-10T10:00:00")!!.zone) // local: the device zone applies
        assertEquals(1234L, IsoTimes.parse("1234")!!.millis)
        assertNull(IsoTimes.parse("tomorrow"))
        assertNull(IsoTimes.parse(""))
    }

    @Test fun paramsBecomeARequest() {
        val r = IngestParams.toRequest(
            mapOf("type" to "coffee", "amount" to "2", "field.size" to "big", "tags" to "a, b", "notes" to "hi", "external_id" to "x1", "start" to "2026-03-10T09:00:00Z"),
            IngestAction.LOG, SourceKind.INTENT_API,
        )
        assertEquals("coffee", r.definitionKey)
        assertEquals(mapOf("amount" to "2", "size" to "big"), r.fields)
        assertEquals(setOf("a", "b"), r.tags)
        assertEquals("x1", r.externalId)
        assertEquals("UTC", r.zone)
        assertEquals(SourceKind.INTENT_API, r.source)
    }

    @Test fun badParamsAreReportedNotGuessed() {
        assertEquals("missing_type", assertFailsWith<IngestParams.Invalid> { IngestParams.toRequest(emptyMap(), IngestAction.LOG, SourceKind.DEEP_LINK) }.code)
        val e = assertFailsWith<IngestParams.Invalid> { IngestParams.toRequest(mapOf("type" to "x", "end" to "never"), IngestAction.LOG, SourceKind.DEEP_LINK) }
        assertEquals("bad_time", e.code)
        assertEquals("end", e.detail)
    }

    @Test fun automaticSourcesAreTheOnesThatGoThroughReview() {
        assertTrue(SourceKind.INTENT_API.automatic && SourceKind.IMPORT.automatic)
        assertTrue(listOf(SourceKind.FORM, SourceKind.QUICK_LOG, SourceKind.WIDGET, SourceKind.NFC, SourceKind.SHORTCUT, SourceKind.DEEP_LINK).none { it.automatic })
    }
}
