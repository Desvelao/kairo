package app.event_scope.core.analytics

import app.event_scope.core.model.EventMode
import app.event_scope.core.model.FieldValue
import java.time.ZoneId

/** What the engine needs to know about one record. Built by the data layer; has no Android or Room types. */
data class EngineRecord(
    val id: String,
    val definitionId: String,
    val categoryId: String?,
    val mode: EventMode,
    val startAt: Long,
    /** Null on a DURATION record means in progress. POINT records never have an end. */
    val endAt: Long?,
    val startZone: String,
    val tagIds: Set<String> = emptySet(),
    val values: List<FieldValue> = emptyList(),
) {
    val isDuration get() = mode == EventMode.DURATION
    val isInProgress get() = isDuration && endAt == null

    fun zone(fallback: ZoneId): ZoneId = zones.getOrPut(startZone) { runCatching { ZoneId.of(startZone) }.getOrNull() } ?: fallback

    private companion object {
        /** Parsing a zone ID is slow and a dataset has a handful of them, so each is parsed once. */
        val zones = java.util.concurrent.ConcurrentHashMap<String, ZoneId?>()
    }
}

/**
 * Supplies confirmed, non-deleted records of the given event types. The range is a hint for SQL pushdown:
 * implementations return records that start before [toMillis] and end after [fromMillis] (or have no end);
 * the engine filters exactly.
 */
interface RecordSource {
    /** [needs] says which child rows the query will read, so the source can skip loading the rest. */
    suspend fun records(definitionIds: List<String>, fromMillis: Long?, toMillis: Long?, needs: Needs = Needs.ALL): List<EngineRecord>
}

/** Which child rows of a record a query reads: values of these fields (null = all fields) and, optionally, tags. */
data class Needs(val fieldIds: Set<String>? = null, val tags: Boolean = true) {
    companion object { val ALL = Needs() }
}
