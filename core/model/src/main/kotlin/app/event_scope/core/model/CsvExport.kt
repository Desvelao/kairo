package app.event_scope.core.model

import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * CSV export of one event type: one row per record, one column per field. Pure and streaming: rows are appended to
 * an [Appendable] as they come, so any number of records fits.
 *
 * Columns: `start`, `end`, `zone`, `notes`, `tags`, then every field (archived ones too, their values are history).
 * Timestamps are ISO 8601 with the offset of the zone the record was logged in; MULTI_SELECT values and tags are
 * joined with `;`; a select shows its option's label; DURATION is in seconds; BOOLEAN is `true` / `false`.
 * Quoting follows RFC 4180 (CRLF line ends). Text that a spreadsheet would run as a formula is prefixed with `'`.
 */
class CsvExporter(
    private val definition: EventDefinition,
    fields: List<FieldDefinition>,
    private val options: Map<String, FieldOption>,
    private val tagNames: Map<String, String>,
) {
    private val fields = fields.sortedBy { it.displayOrder }

    fun header(out: Appendable) = row(out, FIXED + fields.map { it.name })

    fun record(out: Appendable, r: EventRecord) {
        val byField = r.values.groupBy { it.fieldId }
        row(
            out,
            listOf(
                iso(r.startAt, r.startZone), r.endAt?.let { iso(it, r.endZone ?: r.startZone) }.orEmpty(), r.startZone,
                safe(r.notes), r.tagIds.mapNotNull { tagNames[it] }.sorted().joinToString(";") { safe(it) },
            ) + fields.map { f -> cell(f, byField[f.meta.id].orEmpty()) },
        )
    }

    private fun cell(f: FieldDefinition, values: List<FieldValue>): String = when (f.type) {
        FieldType.TEXT -> values.firstOrNull()?.text?.let(::safe).orEmpty()
        FieldType.NUMBER, FieldType.RATING, FieldType.DURATION -> values.firstOrNull()?.num?.let(::number).orEmpty()
        FieldType.BOOLEAN -> values.firstOrNull()?.bool?.toString().orEmpty()
        FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT ->
            values.mapNotNull { v -> v.optionId?.let { options[it]?.label ?: it } }.joinToString(";") { safe(it) }
    }

    private fun number(d: Double) = if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    /** A spreadsheet runs a cell that starts with one of these as a formula; a leading `'` keeps it text. */
    private fun safe(s: String) = CsvText.safe(s)

    private fun row(out: Appendable, cells: List<String>) {
        cells.forEachIndexed { i, c -> if (i > 0) out.append(','); out.append(quote(c)) }
        out.append("\r\n")
    }

    private fun quote(s: String) = CsvText.quote(s)

    private fun iso(millis: Long, zone: String): String {
        val z = try { ZoneId.of(zone) } catch (e: DateTimeException) { ZoneOffset.UTC }
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(millis).atZone(z))
    }

    companion object {
        val FIXED = listOf("start", "end", "zone", "notes", "tags")
    }
}

/** RFC 4180 quoting and the spreadsheet-formula guard, shared by every CSV writer. */
internal object CsvText {
    private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')

    fun safe(s: String) = if (s.isNotEmpty() && s[0] in FORMULA_STARTS) "'$s" else s

    fun quote(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun row(out: Appendable, cells: List<String>) {
        cells.forEachIndexed { i, c -> if (i > 0) out.append(','); out.append(quote(c)) }
        out.append("\r\n")
    }
}

/**
 * CSV of one widget's result: the dimension columns (keys as the user reads them, via [keyLabel]) then one column per
 * measure. A null cell ("no value") is left empty, never written as 0. Numbers are written as numbers: only text
 * (headers, keys) gets the formula guard, so a negative value stays a number.
 */
object ResultTableCsv {
    fun write(
        table: ResultTable, out: Appendable, keyLabel: (dimension: String, key: String) -> String = { _, k -> k },
        dimensionTitle: (dimension: String) -> String = { it },
    ) {
        CsvText.row(out, (table.dimensions.map(dimensionTitle) + table.measures).map(CsvText::safe))
        table.rows.forEach { r ->
            val keys = r.keys.mapIndexed { i, k -> CsvText.safe(keyLabel(table.dimensions.getOrElse(i) { "" }, k)) }
            CsvText.row(out, keys + r.values.map { v -> v?.let(::number).orEmpty() })
        }
    }

    private fun number(d: Double) = if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
}
