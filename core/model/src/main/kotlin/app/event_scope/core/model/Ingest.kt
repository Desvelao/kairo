package app.event_scope.core.model

import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Automatic sources land in the review inbox unless trusted; manual ones (form, quick log, widget, NFC, shortcut, link) save directly. */
val SourceKind.automatic: Boolean get() = this == SourceKind.INTENT_API || this == SourceKind.IMPORT

/** What one ingestion attempt did. */
sealed interface IngestOutcome {
    /** [inbox] is true when the record waits for review; [updated] when an existing one (same source and external ID) was changed. */
    data class Saved(val recordId: String, val inbox: Boolean, val updated: Boolean, val definitionName: String, val timerStarted: Boolean = false) : IngestOutcome
    data class Stopped(val recordId: String, val definitionName: String) : IngestOutcome
    /** Nothing was written, for the reason in [code]: unknown_type, unknown_field, bad_value, source_paused, nothing_running, validation... */
    data class Rejected(val code: String, val detail: String? = null) : IngestOutcome
    /** Nothing was written because the item must not be applied again: a discarded or deleted one (tombstone) or one the user edited. */
    data class Skipped(val code: String) : IngestOutcome
}

data class IngestSource(val meta: SyncMeta, val type: SourceKind, val name: String, val trusted: Boolean, val paused: Boolean)

data class ApiCaller(val meta: SyncMeta, val packageName: String, val signingCertHash: String, val approvedAt: Long?, val revokedAt: Long?) {
    val active get() = approvedAt != null && revokedAt == null
}

/** One request an ingestion source made, with what happened to it. [source] is the kind of source it came from. */
data class IngestLogEntry(val meta: SyncMeta, val sourceId: String, val receivedAt: Long, val outcome: String, val recordId: String?, val error: String?, val source: SourceKind? = null)

interface IngestRepository {
    /** The source row for this kind, created on first use. */
    suspend fun source(kind: SourceKind): IngestSource
    suspend fun setTrusted(kind: SourceKind, trusted: Boolean)
    suspend fun setPaused(kind: SourceKind, paused: Boolean)
    fun observeSources(): Flow<List<IngestSource>>

    fun observeCallers(): Flow<List<ApiCaller>>
    suspend fun caller(packageName: String): ApiCaller?
    /** Approves (or re-approves after a signing certificate change) a calling app. */
    suspend fun approve(packageName: String, certHash: String)
    suspend fun revoke(packageName: String)

    suspend fun log(source: SourceKind, outcome: String, recordId: String?, error: String?)
    /** The most recent log entries first. */
    fun observeLog(limit: Int = 200): Flow<List<IngestLogEntry>>
    /** Hides every entry (soft delete: rows are never removed outside a compaction after a backup). */
    suspend fun clearLog()

    fun observePending(): Flow<List<EventRecord>>
    fun observePendingCount(): Flow<Int>
    suspend fun confirm(ids: List<String>)
    /** Discarding keeps the row (deleted) so its external ID stays as a tombstone and is not offered again. */
    suspend fun discard(ids: List<String>)
}

/** Turns the text an automation sends into typed field values, with the same rules as the form. */
object FieldParser {
    class Failure(val code: String) : Exception(code)

    /** Parses [text] for [field]; [options] are the field's options (labels match ignoring case, IDs match exactly). */
    fun parse(field: FieldDefinition, options: List<FieldOption>, text: String): List<FieldValue> {
        val id = field.meta.id
        val t = text.trim()
        fun num(): Double = t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw Failure("bad_value")
        fun option(label: String): FieldValue {
            val o = options.firstOrNull { it.meta.id == label } ?: options.firstOrNull { it.label.equals(label.trim(), ignoreCase = true) } ?: throw Failure("unknown_option")
            return FieldValue(id, optionId = o.meta.id)
        }
        return when (field.type) {
            FieldType.TEXT -> listOf(FieldValue(id, text = t))
            FieldType.NUMBER -> listOf(FieldValue(id, num = num()))
            // an automation sends durations in seconds, the unit they are stored in
            FieldType.DURATION -> listOf(FieldValue(id, num = num()))
            FieldType.RATING -> listOf(FieldValue(id, num = num()))
            FieldType.BOOLEAN -> listOf(
                FieldValue(
                    id, bool = when (t.lowercase()) {
                        "true", "yes", "y", "1", "on" -> true
                        "false", "no", "n", "0", "off" -> false
                        else -> throw Failure("bad_value")
                    },
                ),
            )
            FieldType.SINGLE_SELECT -> listOf(option(t))
            FieldType.MULTI_SELECT -> t.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct().map(::option)
        }
    }
}

/** ISO 8601 timestamps from automations: an instant, an offset, a zone, a local time (device zone), or epoch milliseconds. */
object IsoTimes {
    data class Parsed(val millis: Long, /** The zone the sender gave, or null when the device zone should be used. */ val zone: String?)

    fun parse(text: String): Parsed? {
        val t = text.trim()
        if (t.isEmpty()) return null
        t.toLongOrNull()?.let { return Parsed(it, null) }
        runCatching { ZonedDateTime.parse(t) }.getOrNull()?.let { return Parsed(it.toInstant().toEpochMilli(), when { t.contains('[') -> it.zone.id; t.endsWith('Z') -> "UTC"; else -> null }) }
        runCatching { OffsetDateTime.parse(t) }.getOrNull()?.let { return Parsed(it.toInstant().toEpochMilli(), null) }
        runCatching { Instant.parse(t) }.getOrNull()?.let { return Parsed(it.toEpochMilli(), "UTC") }
        runCatching { LocalDateTime.parse(t) }.getOrNull()?.let { return Parsed(it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), null) }
        return null
    }
}

/** Maps flat key/value parameters (intent extras or deep-link query) to an [IngestRequest]. */
object IngestParams {
    private val reserved = setOf("type", "start", "end", "zone", "notes", "tags", "external_id", "id", "action")

    class Invalid(val code: String, val detail: String? = null) : Exception(code)

    /**
     * `type` is the event type key (or ID). Every other key that is not reserved is a field key; `field.<key>` also works.
     * `tags` is comma separated. [action] decides log, start or stop.
     */
    fun toRequest(params: Map<String, String>, action: IngestAction, source: SourceKind): IngestRequest {
        val type = params["type"]?.trim().orEmpty().ifEmpty { throw Invalid("missing_type") }
        val start = params["start"]?.let { IsoTimes.parse(it) ?: throw Invalid("bad_time", "start") }
        val end = params["end"]?.let { IsoTimes.parse(it) ?: throw Invalid("bad_time", "end") }
        val fields = params.filterKeys { it !in reserved }.mapKeys { it.key.removePrefix("field.") }.filterKeys { it.isNotBlank() }
        return IngestRequest(
            action = action, definitionKey = type, startAt = start?.millis, endAt = end?.millis,
            zone = start?.zone ?: end?.zone ?: params["zone"]?.takeIf { z -> runCatching { ZoneId.of(z) }.isSuccess },
            fields = fields, tags = params["tags"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty(),
            notes = params["notes"].orEmpty(), source = source, externalId = (params["external_id"] ?: params["id"])?.takeIf { it.isNotBlank() },
        )
    }
}
