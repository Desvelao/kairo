package app.event_scope.core.data

import app.event_scope.core.analytics.EngineRecord
import app.event_scope.core.analytics.Needs
import app.event_scope.core.analytics.RecordSource
import app.event_scope.core.model.EventMode
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Feeds the analytics engine from SQL. Type and range are filtered in SQL; only the columns the engine reads are
 * loaded, and values and tags come as one joined query each, and only when the query uses them.
 */
@Singleton
class RoomRecordSource @Inject constructor(private val db: AppDatabase) : RecordSource {
    override suspend fun records(definitionIds: List<String>, fromMillis: Long?, toMillis: Long?, needs: Needs): List<EngineRecord> {
        if (definitionIds.isEmpty()) return emptyList()
        val dao = db.recordDao()
        val defs = db.definitionDao().getMany(definitionIds).associateBy { it.id }
        val rows = dao.lite(definitionIds, fromMillis, toMillis)
        val fields = needs.fieldIds
        val values = when {
            fields == null -> db.recordDao().let { d -> rows.map { it.id }.chunked(CHUNK).flatMap { d.valuesFor(it) } }
            fields.isEmpty() -> emptyList()
            else -> dao.valuesJoin(definitionIds, fields, fromMillis, toMillis)
        }.groupBy { it.recordId }
        val tags = if (needs.tags) dao.tagsJoin(definitionIds, fromMillis, toMillis).groupBy({ it.recordId }, { it.tagId }) else emptyMap()
        val modes = defs.mapValues { EventMode.valueOf(it.value.mode) }
        return rows.mapNotNull { r ->
            val def = defs[r.definitionId] ?: return@mapNotNull null
            EngineRecord(
                id = r.id, definitionId = r.definitionId, categoryId = def.categoryId, mode = modes.getValue(r.definitionId),
                startAt = r.startAt, endAt = r.endAt, startZone = r.startZone,
                tagIds = tags[r.id]?.toSet().orEmpty(), values = values[r.id]?.map { it.toModel() }.orEmpty(),
            )
        }
    }

    private companion object { const val CHUNK = 500 }
}
