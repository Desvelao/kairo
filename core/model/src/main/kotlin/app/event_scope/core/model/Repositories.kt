package app.event_scope.core.model

import kotlinx.coroutines.flow.Flow

/** Thrown when a write fails validation; carries every problem found. */
class ValidationException(val errors: List<ValidationError>) : Exception(errors.joinToString("; ") { it.code })

data class ValidationError(val code: String, val fieldId: String? = null)

enum class RecordSort { NEWEST, OLDEST, LONGEST, SHORTEST }

enum class RecordStatus { ALL, RUNNING, COMPLETED }

/** What the Events list asks for. Everything is applied in SQL, so it stays fast with 100,000 records. */
data class RecordQuery(
    /** Matches notes, event type names, text values, option labels and tag names, ignoring case. */
    val text: String = "",
    val definitionIds: Set<String> = emptySet(),
    val tagIds: Set<String> = emptySet(),
    val fromMillis: Long? = null,
    val toMillis: Long? = null,
    val status: RecordStatus = RecordStatus.ALL,
    val sort: RecordSort = RecordSort.NEWEST,
    /** Records of event types in any of these categories. */
    val categoryIds: Set<String> = emptySet(),
)

interface DefinitionRepository {
    fun observeCategories(): Flow<List<Category>>
    fun observeDefinitions(includeArchived: Boolean = false): Flow<List<EventDefinition>>
    suspend fun getDefinition(id: String): EventDefinition?
    suspend fun getDefinitionByKey(key: String): EventDefinition?
    suspend fun getFields(definitionId: String, includeArchived: Boolean = false): List<FieldDefinition>
    suspend fun getOptions(fieldId: String): List<FieldOption>
    suspend fun saveCategory(category: Category)
    /** Applies the definition-change rules; throws [ValidationException] when a rule blocks the change. */
    suspend fun saveDefinition(definition: EventDefinition, fields: List<FieldDefinition>, options: List<FieldOption>)
    suspend fun archiveField(fieldId: String)
    suspend fun deleteDefinition(id: String)
}

interface RecordRepository {
    fun observeRecords(definitionId: String? = null, limit: Int = 100): Flow<List<EventRecord>>
    fun observeRunning(): Flow<List<EventRecord>>
    suspend fun getRecord(id: String): EventRecord?
    /** Validates against the definition, then inserts or updates (matching on source + externalId when present). */
    suspend fun save(record: EventRecord): EventRecord
    suspend fun delete(id: String)
    suspend fun undelete(id: String)
    suspend fun countFor(definitionId: String): Int
    /** One page of confirmed, non-deleted records matching [query]. */
    suspend fun page(query: RecordQuery, limit: Int, offset: Int): List<EventRecord>
    suspend fun countMatching(query: RecordQuery): Int
    /** A record by its source and external ID, deleted ones included (a deleted one is a tombstone). */
    suspend fun findByExternal(source: SourceKind, externalId: String): EventRecord?
    /** Emits the time of the latest change to any record (including deletes), so cached results can be invalidated. */
    fun observeLastChange(): Flow<Long>
    /** Records of this type that start in [fromMillis, toMillis). */
    suspend fun countInRange(definitionId: String, fromMillis: Long, toMillis: Long): Int
    /** A running timer of this type, if any (the earliest when there are several). */
    suspend fun runningOf(definitionId: String): List<EventRecord>
}

/** Named Events-list searches. Deleting is soft (a future sync needs the tombstone). */
interface SavedFilterRepository {
    /** By name, case ignored. */
    fun observeAll(): Flow<List<SavedFilter>>
    suspend fun save(name: String, filterJson: String): SavedFilter
    suspend fun delete(id: String)
}
