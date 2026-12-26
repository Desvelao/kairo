package app.event_scope.core.data

import app.event_scope.core.model.*
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** What a one-tap capture did, so the UI can offer Undo and Edit. */
sealed interface CaptureResult {
    /** A point event was logged now. */
    data class Logged(val record: EventRecord, val definition: EventDefinition) : CaptureResult
    /** A timer was started. */
    data class Started(val record: EventRecord, val definition: EventDefinition) : CaptureResult
    /** The type already has a running timer: the caller must ask whether to stop it or start another. */
    data class AlreadyRunning(val running: List<EventRecord>, val definition: EventDefinition) : CaptureResult
    /** The type cannot be captured in one tap (a required field has no default, or it is archived). */
    data class NotQuickLoggable(val definition: EventDefinition) : CaptureResult
}

/**
 * One-tap capture: quick log, timers, stop and undo. Every write goes through [RecordRepository], so it gets the
 * same validation as the form. The notification, the widget and the form all use this class.
 */
@Singleton
class CaptureService @Inject constructor(
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) {
    private fun zone() = ZoneId.systemDefault().id

    /** POINT: logs now with the defaults. DURATION: starts a timer, unless one runs and [allowSecond] is false. */
    suspend fun quickLog(definitionId: String, allowSecond: Boolean = false, source: SourceKind = SourceKind.QUICK_LOG): CaptureResult {
        val def = definitions.getDefinition(definitionId) ?: error("unknown event type $definitionId")
        val fields = definitions.getFields(definitionId)
        if (def.archived || !DefinitionRules.canBeQuickLog(fields)) return CaptureResult.NotQuickLoggable(def)
        if (def.mode == EventMode.DURATION && !allowSecond) {
            val running = records.runningOf(definitionId)
            if (running.isNotEmpty()) return CaptureResult.AlreadyRunning(running, def)
        }
        val now = clock.nowMillis()
        val saved = records.save(
            EventRecord(
                meta = SyncMeta(ids.newId(), now, now, null, deviceId.value),
                definitionId = definitionId, startAt = now, endAt = null, startZone = zone(), source = source,
                values = fields.filter { !it.archived }.flatMap { FieldDefaults.parse(it) },
            ),
        )
        return if (def.mode == EventMode.POINT) CaptureResult.Logged(saved, def) else CaptureResult.Started(saved, def)
    }

    /** Stops a running timer now. Returns null if it is not running (already stopped or deleted). */
    suspend fun stop(recordId: String): EventRecord? {
        val record = records.getRecord(recordId) ?: return null
        if (record.endAt != null) return null
        val end = maxOf(clock.nowMillis(), record.startAt)
        return records.save(record.copy(endAt = end, endZone = zone()))
    }

    /** Undo of a one-tap capture: a soft delete, so it also works after the screen is gone. */
    suspend fun undo(recordId: String) = records.delete(recordId)
}
