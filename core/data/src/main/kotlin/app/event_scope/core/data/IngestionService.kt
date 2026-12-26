package app.event_scope.core.data

import app.event_scope.core.model.*
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one way in for every source that is not the form's own save: automation apps, links, NFC tags, shortcuts and, later,
 * sensors and files. It resolves the event type by key, parses fields by key, validates exactly as the form does (through
 * [RecordRepository.save]), protects against duplicates, routes automatic sources to the review inbox and logs every attempt.
 */
@Singleton
class IngestionService @Inject constructor(
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
    private val tags: TagRepository,
    private val ingest: IngestRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) {
    suspend fun ingest(req: IngestRequest): IngestOutcome {
        val outcome = try {
            run(req)
        } catch (e: ValidationException) {
            IngestOutcome.Rejected("validation", e.errors.joinToString(",") { listOfNotNull(it.code, it.fieldId).joinToString(":") })
        }
        val (name, id, error) = when (outcome) {
            is IngestOutcome.Saved -> Triple(if (outcome.inbox) "saved_inbox" else if (outcome.updated) "updated" else "saved", outcome.recordId, null)
            is IngestOutcome.Stopped -> Triple("stopped", outcome.recordId, null)
            is IngestOutcome.Rejected -> Triple("rejected", null, listOfNotNull(outcome.code, outcome.detail).joinToString(": "))
            is IngestOutcome.Skipped -> Triple("skipped", null, outcome.code)
        }
        ingest.log(req.source, name, id, error)
        return outcome
    }

    private suspend fun run(req: IngestRequest): IngestOutcome {
        val source = ingest.source(req.source)
        if (source.paused) return IngestOutcome.Rejected("source_paused")
        val def = definitions.getDefinitionByKey(req.definitionKey) ?: definitions.getDefinition(req.definitionKey)
            ?: return IngestOutcome.Rejected("unknown_type", req.definitionKey)
        if (def.archived) return IngestOutcome.Rejected("type_archived", def.key)
        val now = clock.nowMillis()
        val zone = req.zone ?: ZoneId.systemDefault().id

        if (req.action == IngestAction.STOP) {
            if (def.mode != EventMode.DURATION) return IngestOutcome.Rejected("not_a_duration", def.key)
            // The earliest timer that is still running; there can be several, one stop ends one.
            val running = records.runningOf(def.meta.id).firstOrNull() ?: return IngestOutcome.Rejected("nothing_running", def.key)
            val end = maxOf(req.endAt ?: now, running.startAt)
            return IngestOutcome.Stopped(records.save(running.copy(endAt = end, endZone = zone)).meta.id, def.name)
        }
        if (req.action == IngestAction.START && def.mode != EventMode.DURATION) return IngestOutcome.Rejected("not_a_duration", def.key)

        val fields = definitions.getFields(def.meta.id)
        val byKey = fields.associateBy { it.key }
        val values = ArrayList<FieldValue>()
        for ((key, text) in req.fields) {
            val field = byKey[key] ?: return IngestOutcome.Rejected("unknown_field", key)
            try {
                values += FieldParser.parse(field, definitions.getOptions(field.meta.id), text)
            } catch (e: FieldParser.Failure) {
                return IngestOutcome.Rejected(e.code, key)
            }
        }
        // Like a quick log, fields the sender did not mention get their default.
        val given = values.map { it.fieldId }.toSet()
        fields.filter { it.meta.id !in given }.forEach { values += FieldDefaults.parse(it) }

        val existing = req.externalId?.let { records.findByExternal(req.source, it) }
        if (existing != null) {
            if (existing.meta.deletedAt != null) return IngestOutcome.Skipped("tombstone") // discarded or deleted: never offered again
            if (existing.userEdited && req.source.automatic) return IngestOutcome.Skipped("user_edited") // an automation never overwrites the user's edit
        }
        val pending = req.source.automatic && !source.trusted && existing?.reviewState != ReviewState.CONFIRMED
        val start = req.startAt ?: now
        val end = if (def.mode == EventMode.DURATION && req.action == IngestAction.LOG) req.endAt else null
        val saved = records.save(
            EventRecord(
                meta = SyncMeta(existing?.meta?.id ?: ids.newId(), now, now, null, deviceId.value), definitionId = def.meta.id,
                startAt = start, endAt = end, startZone = zone, endZone = if (end != null) zone else null, notes = req.notes,
                source = req.source, externalId = req.externalId, reviewState = if (pending) ReviewState.PENDING else ReviewState.CONFIRMED,
                userEdited = false, values = values, tagIds = tags.idsForNames(req.tags),
            ),
        )
        return IngestOutcome.Saved(saved.meta.id, inbox = pending, updated = existing != null, definitionName = def.name, timerStarted = def.mode == EventMode.DURATION && end == null)
    }
}
