package app.event_scope.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * Default values are stored as JSON on the field: a number, a string, a boolean, or for MULTI_SELECT an array of
 * option IDs. SINGLE_SELECT stores the option ID as a string.
 */
object FieldDefaults {
    private val json = Json

    fun parse(field: FieldDefinition): List<FieldValue> {
        val raw = field.defaultJson ?: return emptyList()
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val items = if (element is JsonArray) element.map { it as? JsonPrimitive ?: return emptyList() } else listOf(element as? JsonPrimitive ?: return emptyList())
        val id = field.meta.id
        return when (field.type) {
            FieldType.NUMBER, FieldType.RATING, FieldType.DURATION -> items.take(1).mapNotNull { p -> p.doubleOrNull?.let { FieldValue(id, num = it) } }
            FieldType.BOOLEAN -> items.take(1).mapNotNull { p -> p.booleanOrNull?.let { FieldValue(id, bool = it) } }
            FieldType.TEXT -> items.take(1).filter { it.isString }.map { FieldValue(id, text = it.content) }
            FieldType.SINGLE_SELECT -> items.take(1).filter { it.isString }.map { FieldValue(id, optionId = it.content) }
            FieldType.MULTI_SELECT -> items.filter { it.isString }.map { FieldValue(id, optionId = it.content) }
        }
    }

    /** JSON text for a default, the inverse of [parse]. */
    fun encode(values: List<FieldValue>): String? {
        if (values.isEmpty()) return null
        fun one(v: FieldValue): JsonPrimitive = v.num?.let { JsonPrimitive(it) } ?: v.bool?.let { JsonPrimitive(it) }
            ?: v.text?.let { JsonPrimitive(it) } ?: JsonPrimitive(v.optionId)
        return if (values.size == 1) one(values.first()).toString() else JsonArray(values.map(::one)).toString()
    }
}

/** When a reminder fires. Weekdays are ISO numbers (Monday = 1); empty means every day. */
@Serializable
data class ReminderSchedule(
    val kind: Kind = Kind.AT_TIME,
    val hour: Int,
    val minute: Int,
    val weekdays: Set<Int> = emptySet(),
) {
    enum class Kind {
        /** Always notify at the time. */
        AT_TIME,
        /** Notify at the time only if the event type was not logged that day. */
        IF_NOT_LOGGED,
    }

    init {
        require(hour in 0..23 && minute in 0..59) { "invalid time" }
        require(weekdays.all { it in 1..7 }) { "invalid weekday" }
    }

    /** Next moment strictly after [afterMillis] at the scheduled wall-clock time on an allowed day. */
    fun nextFire(afterMillis: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(afterMillis).atZone(zone).toLocalDate()
        for (d in 0L..8L) {
            val date = today.plusDays(d)
            if (weekdays.isNotEmpty() && date.dayOfWeek.value !in weekdays) continue
            val at = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
            if (at > afterMillis) return at
        }
        error("unreachable: a valid schedule fires within 8 days")
    }

    fun toJson(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun fromJson(text: String): ReminderSchedule? = runCatching { Json { ignoreUnknownKeys = true }.decodeFromString(serializer(), text) }.getOrNull()
        val everyDay: Set<Int> = DayOfWeek.entries.map { it.value }.toSet()
    }
}

interface TagRepository {
    fun observeTags(): Flow<List<Tag>>
    /** IDs for these names (case-insensitive), creating the tags that do not exist yet. */
    suspend fun idsForNames(names: Collection<String>): Set<String>
    suspend fun namesFor(ids: Collection<String>): List<String>
}

interface ReminderRepository {
    fun observeAll(): Flow<List<Reminder>>
    suspend fun forDefinition(definitionId: String): Reminder?
    suspend fun get(id: String): Reminder?
    suspend fun save(reminder: Reminder)
    suspend fun delete(id: String)
}
