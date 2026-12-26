package app.event_scope.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class CsvExportTest {
    private fun meta(id: String) = SyncMeta(id, 0, 0, null, "dev")
    private val def = EventDefinition(meta("d"), null, "run", "Run", mode = EventMode.DURATION)
    private fun field(id: String, name: String, type: FieldType, order: Int) = FieldDefinition(meta(id), "d", id, name, type, displayOrder = order)
    private val fields = listOf(
        field("note", "Note, long", FieldType.TEXT, 0), field("km", "Distance", FieldType.NUMBER, 1), field("hard", "Hard", FieldType.BOOLEAN, 2),
        field("kind", "Kind", FieldType.SINGLE_SELECT, 3), field("gear", "Gear", FieldType.MULTI_SELECT, 4),
    )
    private val options = listOf("road" to "Road", "shoes" to "Shoes", "watch" to "Watch").associate { (id, l) -> id to FieldOption(meta(id), "x", l) }
    private val exporter = CsvExporter(def, fields, options, mapOf("t1" to "morning", "t2" to "rain"))

    private fun csv(vararg r: EventRecord) = buildString { exporter.header(this); r.forEach { exporter.record(this, it) } }

    private fun rec(values: List<FieldValue>, notes: String = "", tags: Set<String> = emptySet(), end: Long? = 1_800_000L, zone: String = "Europe/Madrid") =
        EventRecord(meta("r"), "d", 0L, end, zone, notes = notes, values = values, tagIds = tags)

    @Test fun headerHasFixedColumnsThenOneColumnPerFieldInDisplayOrder() {
        assertEquals("start,end,zone,notes,tags,\"Note, long\",Distance,Hard,Kind,Gear\r\n", csv())
    }

    @Test fun oneRowWithEveryFieldType() {
        val r = rec(
            listOf(FieldValue("note", text = "easy"), FieldValue("km", num = 5.5), FieldValue("hard", bool = false), FieldValue("kind", optionId = "road"),
                FieldValue("gear", optionId = "shoes"), FieldValue("gear", optionId = "watch")),
            notes = "felt good", tags = setOf("t2", "t1"),
        )
        assertEquals(
            "start,end,zone,notes,tags,\"Note, long\",Distance,Hard,Kind,Gear\r\n" +
                "1970-01-01T01:00:00+01:00,1970-01-01T01:30:00+01:00,Europe/Madrid,felt good,morning;rain,easy,5.5,false,Road,Shoes;Watch\r\n",
            csv(r),
        )
    }

    @Test fun timestampsUseTheZoneTheRecordWasLoggedIn() {
        val line = csv(rec(emptyList(), zone = "America/New_York", end = null)).lines()[1]
        assertEquals("1969-12-31T19:00:00-05:00,,America/New_York,,,,,,,", line)
    }

    @Test fun missingValuesAreEmptyNotZero() {
        assertEquals("1970-01-01T01:00:00+01:00,1970-01-01T01:30:00+01:00,Europe/Madrid,,,,,,,", csv(rec(emptyList())).lines()[1])
    }

    @Test fun quotesCommasAndNewlinesAreEscaped() {
        val line = csv(rec(emptyList(), notes = "he said \"go\",\nthen left")).substringAfter("\r\n")
        assertEquals("1970-01-01T01:00:00+01:00,1970-01-01T01:30:00+01:00,Europe/Madrid,\"he said \"\"go\"\",\nthen left\",,,,,,\r\n", line)
    }

    @Test fun textThatLooksLikeAFormulaIsKeptAsText() {
        val line = csv(rec(listOf(FieldValue("note", text = "=HYPERLINK(\"x\")"), FieldValue("km", num = -3.0)), notes = "+1 more")).lines()[1]
        assertEquals(true, line.contains(",'+1 more,,"))
        assertEquals(true, line.contains("'=HYPERLINK"))
        assertEquals(true, line.contains(",-3,")) // a number is not text: not prefixed
    }

    @Test fun unknownOptionFallsBackToItsIdAndBadZoneToUtc() {
        val line = csv(rec(listOf(FieldValue("kind", optionId = "gone")), zone = "Nowhere/Land")).lines()[1]
        assertEquals("1970-01-01T00:00:00Z,1970-01-01T00:30:00Z,Nowhere/Land,,,,,,gone,", line)
    }

    @Test fun resultTableCsvWritesKeysThenMeasuresAndLeavesGapsEmpty() {
        val t = ResultTable(
            listOf("weekday"), listOf("count", "avg"),
            listOf(ResultRow(listOf("1"), listOf(3.0, 1.5)), ResultRow(listOf("=2"), listOf(-4.0, null))),
        )
        val out = buildString { ResultTableCsv.write(t, this, keyLabel = { _, k -> if (k == "1") "Mon, early" else k }) }
        assertEquals("weekday,count,avg\r\n\"Mon, early\",3,1.5\r\n'=2,-4,\r\n", out)
    }
}
