package app.event_scope.core.data

import androidx.room.withTransaction
import app.event_scope.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomDefinitionRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
) : DefinitionRepository {
    private val categories get() = db.categoryDao()
    private val dao get() = db.definitionDao()
    private val records get() = db.recordDao()

    override fun observeCategories(): Flow<List<Category>> = categories.observeAll().map { l -> l.map { it.toModel() } }
    override fun observeDefinitions(includeArchived: Boolean): Flow<List<EventDefinition>> =
        dao.observeAll(includeArchived).map { l -> l.map { it.toModel() } }
    override suspend fun getDefinition(id: String) = dao.get(id)?.toModel()
    override suspend fun getDefinitionByKey(key: String) = dao.getByKey(key)?.toModel()
    override suspend fun getFields(definitionId: String, includeArchived: Boolean) =
        dao.fields(definitionId, includeArchived).map { it.toModel() }
    override suspend fun getOptions(fieldId: String) = dao.options(fieldId).map { it.toModel() }
    override suspend fun saveCategory(category: Category) = categories.upsert(category.copy(meta = category.meta.copy(updatedAt = clock.nowMillis())).toEntity())

    override suspend fun saveDefinition(definition: EventDefinition, fields: List<FieldDefinition>, options: List<FieldOption>) {
        db.withTransaction {
            val now = clock.nowMillis()
            val old = dao.get(definition.meta.id)?.toModel()
            if (old != null) {
                val oldFields = dao.fields(old.meta.id, includeArchived = true).map { it.toModel() }
                val counts = oldFields.associate { it.meta.id to dao.valueCount(it.meta.id) }
                val errors = DefinitionRules.validateChange(old, definition, records.count(old.meta.id), oldFields, fields, counts)
                if (errors.isNotEmpty()) throw ValidationException(errors)
            } else if (definition.quickLog && !DefinitionRules.canBeQuickLog(fields)) {
                throw ValidationException(listOf(ValidationError("quick_log_needs_defaults")))
            }
            dao.upsert(definition.copy(meta = definition.meta.copy(updatedAt = now)).toEntity())
            fields.forEach { dao.upsertField(it.copy(meta = it.meta.copy(updatedAt = now)).toEntity()) }
            options.forEach { dao.upsertOption(it.copy(meta = it.meta.copy(updatedAt = now)).toEntity()) }
        }
    }

    override suspend fun archiveField(fieldId: String) {
        val f = dao.getField(fieldId) ?: return
        dao.upsertField(f.copy(archived = true, updatedAt = clock.nowMillis()))
    }

    override suspend fun deleteDefinition(id: String) {
        db.withTransaction {
            val now = clock.nowMillis()
            dao.softDelete(id, now)
            dao.softDeleteFields(id, now)
            // Records are soft-deleted too.
            db.openHelper.writableDatabase.execSQL(
                "UPDATE event_record SET deletedAt = ?, updatedAt = ? WHERE definitionId = ? AND deletedAt IS NULL",
                arrayOf<Any>(now, now, id),
            )
        }
    }
}

@Singleton
class RoomRecordRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) : RecordRepository {
    private val dao get() = db.recordDao()
    private val defs get() = db.definitionDao()

    override fun observeRecords(definitionId: String?, limit: Int): Flow<List<EventRecord>> =
        dao.observe(definitionId, limit).map { l -> l.map { hydrate(it) } }
    override fun observeRunning(): Flow<List<EventRecord>> = dao.observeRunning().map { l -> l.map { hydrate(it) } }
    override suspend fun getRecord(id: String) = dao.get(id)?.let { hydrate(it) }
    override suspend fun delete(id: String) = dao.setDeleted(id, clock.nowMillis(), clock.nowMillis())
    override suspend fun undelete(id: String) = dao.setDeleted(id, null, clock.nowMillis())
    override suspend fun countFor(definitionId: String) = dao.count(definitionId)
    override fun observeLastChange(): Flow<Long> = dao.observeLastChange()
    override suspend fun page(query: RecordQuery, limit: Int, offset: Int) = dao.rawPage(RecordSql.page(query, limit, offset)).map { hydrate(it) }
    override suspend fun countMatching(query: RecordQuery) = dao.rawCount(RecordSql.count(query))
    override suspend fun findByExternal(source: SourceKind, externalId: String) = dao.getByExternal(source.name, externalId)?.let { hydrate(it) }
    override suspend fun countInRange(definitionId: String, fromMillis: Long, toMillis: Long) = dao.countInRange(definitionId, fromMillis, toMillis)
    override suspend fun runningOf(definitionId: String) = dao.running(definitionId).map { hydrate(it) }

    private suspend fun hydrate(e: EventRecordEntity) = e.toModel(dao.values(e.id).map { it.toModel() }, dao.tagIds(e.id).toSet())

    override suspend fun save(record: EventRecord): EventRecord = db.withTransaction {
        val now = clock.nowMillis()
        val definition = defs.get(record.definitionId)?.toModel()
            ?: throw ValidationException(listOf(ValidationError("unknown_definition")))
        val fields = defs.fields(definition.meta.id, includeArchived = true).map { it.toModel() }
        val active = fields.associate { f -> f.meta.id to defs.options(f.meta.id).filter { !it.archived }.map { it.id }.toSet() }

        // An existing row with the same (source, externalId) is updated instead of duplicated.
        val existing = record.externalId?.let { dao.getByExternal(record.source.name, it) }
            ?: dao.get(record.meta.id)
        val previous = existing?.let { hydrate(it) }
        val errors = DefinitionRules.validateRecord(definition, fields, record, active, previous)
        if (errors.isNotEmpty()) throw ValidationException(errors)

        val id = existing?.id ?: record.meta.id
        val meta = record.meta.copy(
            id = id, createdAt = existing?.createdAt ?: record.meta.createdAt, updatedAt = now,
            deletedAt = null, deviceId = deviceId.value,
        )
        val saved = record.copy(meta = meta)
        dao.upsert(saved.toEntity())
        val values = saved.values.map {
            FieldValueEntity(ids.newId(), now, now, null, deviceId.value, id, it.fieldId, it.num, it.text, it.bool, it.optionId)
        }
        val tags = saved.tagIds.map { RecordTagEntity(ids.newId(), now, now, null, deviceId.value, id, it) }
        dao.replaceChildren(id, values, tags)
        saved
    }
}

/** Stable per-install device ID written on every row. */
data class DeviceId(val value: String)

@Singleton
class RoomTagRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) : TagRepository {
    private val dao get() = db.miscDao()

    override fun observeTags(): Flow<List<Tag>> = dao.observeTags().map { l ->
        l.map { Tag(SyncMeta(it.id, it.createdAt, it.updatedAt, it.deletedAt, it.deviceId), it.name) }
    }

    override suspend fun idsForNames(names: Collection<String>): Set<String> = db.withTransaction {
        names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.map { name ->
            dao.tagByName(name)?.id ?: ids.newId().also {
                val now = clock.nowMillis()
                dao.upsert(TagEntity(it, now, now, null, deviceId.value, name))
            }
        }.toSet()
    }

    override suspend fun namesFor(ids: Collection<String>): List<String> =
        if (ids.isEmpty()) emptyList() else dao.tagsByIds(ids.toList()).map { it.name }
}

@Singleton
class RoomReminderRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) : ReminderRepository {
    private val dao get() = db.miscDao()
    private fun ReminderEntity.toModel() = Reminder(SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), definitionId, scheduleJson, active)

    override fun observeAll(): Flow<List<Reminder>> = dao.observeReminders().map { l -> l.map { it.toModel() } }
    override suspend fun forDefinition(definitionId: String) = dao.reminderFor(definitionId)?.toModel()
    override suspend fun get(id: String) = dao.reminder(id)?.toModel()
    override suspend fun save(reminder: Reminder) = dao.upsert(
        ReminderEntity(
            reminder.meta.id, reminder.meta.createdAt, clock.nowMillis(), null, reminder.meta.deviceId,
            reminder.definitionId, reminder.scheduleJson, reminder.active,
        ),
    )
    override suspend fun delete(id: String) = dao.softDeleteReminder(id, clock.nowMillis())
}

@Singleton
class RoomGoalRepository @Inject constructor(private val db: AppDatabase, private val clock: Clock) : GoalRepository {
    private val dao get() = db.miscDao()

    private fun GoalEntity.toModel() = Goal(
        SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), name, QueryCodec.decode(queryJson) ?: QueryCodec.broken,
        Period.valueOf(period), Comparator.valueOf(comparator), target, startDate, dashboardId, active,
    )

    override fun observeAll(): Flow<List<Goal>> = dao.observeGoals().map { l -> l.map { it.toModel() } }
    override suspend fun get(id: String) = dao.goal(id)?.toModel()
    override suspend fun save(goal: Goal) = dao.upsert(
        GoalEntity(
            goal.meta.id, goal.meta.createdAt, clock.nowMillis(), null, goal.meta.deviceId, goal.name,
            QueryCodec.encode(goal.query), goal.period.name, goal.comparator.name, goal.target, goal.startDate, goal.active, goal.dashboardId,
        ),
    )
    override suspend fun delete(id: String) = dao.softDeleteGoal(id, clock.nowMillis())
}

@Singleton
class RoomDashboardRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) : DashboardRepository {
    private val dao get() = db.miscDao()

    private fun DashboardEntity.toModel() = Dashboard(SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), name, isDefault, layoutJson, filtersJson)

    private fun WidgetEntity.toModel() = Widget(
        SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), dashboardId, title, VizType.valueOf(vizType),
        // An unreadable query becomes one with no sources, which the UI shows as "source changed" with a fix button.
        QueryCodec.decode(queryJson) ?: QueryCodec.broken, appearanceJson, WidgetSize.valueOf(size), position, schemaVersion,
    )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observeDefault(): Flow<DashboardWithWidgets?> = dao.observeDefaultDashboard().flatMapLatest { d ->
        if (d == null) flowOf(null) else dao.observeWidgets(d.id).map { w -> DashboardWithWidgets(d.toModel(), w.map { it.toModel() }) }
    }

    override suspend fun ensureDefault(): Dashboard = db.withTransaction {
        dao.defaultDashboard()?.toModel() ?: run {
            val now = clock.nowMillis()
            val e = DashboardEntity(ids.newId(), now, now, null, deviceId.value, "Main", true, "{}", "{}")
            dao.upsert(e)
            e.toModel()
        }
    }

    override fun observeAll(): Flow<List<Dashboard>> = dao.observeDashboards().map { list -> list.map { it.toModel() } }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observe(id: String): Flow<DashboardWithWidgets?> = dao.observeDashboard(id).flatMapLatest { d ->
        if (d == null) flowOf(null) else dao.observeWidgets(d.id).map { w -> DashboardWithWidgets(d.toModel(), w.map { it.toModel() }) }
    }

    override suspend fun create(name: String): Dashboard = db.withTransaction {
        val now = clock.nowMillis()
        val isFirst = dao.dashboards().isEmpty()
        val e = DashboardEntity(ids.newId(), now, now, null, deviceId.value, name.trim(), isFirst, "{}", "{}")
        dao.upsert(e)
        e.toModel()
    }

    override suspend fun rename(id: String, name: String) {
        db.withTransaction { dao.dashboard(id)?.let { dao.upsert(it.copy(name = name.trim(), updatedAt = clock.nowMillis())) } }
    }

    override suspend fun delete(id: String): Boolean = db.withTransaction {
        val all = dao.dashboards()
        if (all.none { it.id == id } || all.size <= 1) return@withTransaction false
        val now = clock.nowMillis()
        dao.softDeleteWidgetsOf(id, now)
        dao.softDeleteGoalsOf(id, now)
        dao.softDeleteDashboard(id, now)
        // The default went away: the oldest remaining dashboard takes over, so there is always exactly one.
        if (all.first { it.id == id }.isDefault) dao.setDefaultDashboard(all.first { it.id != id }.id, now)
        true
    }

    override suspend fun setDefault(id: String) {
        db.withTransaction { if (dao.dashboard(id) != null) dao.setDefaultDashboard(id, clock.nowMillis()) }
    }

    override suspend fun getWidget(id: String) = dao.widget(id)?.toModel()

    override suspend fun saveWidget(widget: Widget) {
        db.withTransaction {
            val existing = dao.widget(widget.meta.id)
            val position = existing?.position ?: (dao.maxPosition(widget.dashboardId) + 1)
            dao.upsert(
                WidgetEntity(
                    widget.meta.id, existing?.createdAt ?: widget.meta.createdAt, clock.nowMillis(), null, widget.meta.deviceId,
                    widget.dashboardId, widget.title, widget.vizType.name, QueryCodec.encode(widget.query), widget.appearanceJson,
                    widget.size.name, position, QueryCodec.CURRENT_VERSION,
                ),
            )
        }
    }

    override suspend fun deleteWidget(id: String) = dao.softDeleteWidget(id, clock.nowMillis())

    override suspend fun setFilters(id: String, filters: DashboardFilters) {
        db.withTransaction { dao.dashboard(id)?.let { dao.upsert(it.copy(filtersJson = filters.toJson(), updatedAt = clock.nowMillis())) } }
    }

    override suspend fun setOrder(orderedIds: List<String>) {
        db.withTransaction { orderedIds.forEachIndexed { i, id -> dao.setWidgetPosition(id, i, clock.nowMillis()) } }
    }
}

@Singleton
class RoomIngestRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) : IngestRepository {
    private val dao get() = db.miscDao()
    private val recs get() = db.recordDao()

    private fun IngestSourceEntity.toModel() = IngestSource(SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), SourceKind.valueOf(type), name, trusted, paused)
    private fun ApiCallerEntity.toModel() = ApiCaller(SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), packageName, signingCertHash, approvedAt, revokedAt)

    override suspend fun source(kind: SourceKind): IngestSource = db.withTransaction {
        dao.sourceByType(kind.name)?.toModel() ?: run {
            val now = clock.nowMillis()
            val e = IngestSourceEntity(ids.newId(), now, now, null, deviceId.value, kind.name, kind.name, "{}", trusted = false, paused = false, cursor = null)
            dao.upsert(e); e.toModel()
        }
    }

    private suspend fun update(kind: SourceKind, change: (IngestSourceEntity) -> IngestSourceEntity) {
        source(kind)
        val e = dao.sourceByType(kind.name) ?: return
        dao.upsert(change(e).copy(updatedAt = clock.nowMillis()))
    }

    override suspend fun setTrusted(kind: SourceKind, trusted: Boolean) = update(kind) { it.copy(trusted = trusted) }
    override suspend fun setPaused(kind: SourceKind, paused: Boolean) = update(kind) { it.copy(paused = paused) }
    override fun observeSources(): Flow<List<IngestSource>> = dao.observeIngestSources().map { l -> l.map { it.toModel() } }

    override fun observeCallers(): Flow<List<ApiCaller>> = dao.observeCallers().map { l -> l.map { it.toModel() } }
    override suspend fun caller(packageName: String) = dao.callerByPackage(packageName)?.toModel()

    override suspend fun approve(packageName: String, certHash: String) {
        val now = clock.nowMillis()
        val old = dao.callerByPackage(packageName)
        dao.upsert(
            ApiCallerEntity(old?.id ?: ids.newId(), old?.createdAt ?: now, now, null, deviceId.value, packageName, certHash, approvedAt = now, revokedAt = null),
        )
    }

    override suspend fun revoke(packageName: String) {
        val old = dao.callerByPackage(packageName) ?: return
        val now = clock.nowMillis()
        dao.upsert(old.copy(revokedAt = now, updatedAt = now))
    }

    override suspend fun log(source: SourceKind, outcome: String, recordId: String?, error: String?) {
        val now = clock.nowMillis()
        val sourceId = source(source).meta.id
        dao.upsert(IngestLogEntity(ids.newId(), now, now, null, deviceId.value, sourceId, now, outcome, recordId, error))
    }

    override fun observeLog(limit: Int): Flow<List<IngestLogEntry>> = kotlinx.coroutines.flow.combine(dao.observeLog(limit), dao.observeIngestSources()) { rows, sources ->
        val kinds = sources.associate { it.id to SourceKind.valueOf(it.type) }
        rows.map { IngestLogEntry(SyncMeta(it.id, it.createdAt, it.updatedAt, it.deletedAt, it.deviceId), it.sourceId, it.receivedAt, it.outcome, it.recordId, it.error, kinds[it.sourceId]) }
    }

    override suspend fun clearLog() = dao.softDeleteLog(clock.nowMillis())

    override fun observePending(): Flow<List<EventRecord>> = recs.observePending().map { l ->
        l.map { it.toModel(recs.values(it.id).map { v -> v.toModel() }, recs.tagIds(it.id).toSet()) }
    }
    override fun observePendingCount(): Flow<Int> = recs.observePendingCount()
    override suspend fun confirm(ids: List<String>) { if (ids.isNotEmpty()) recs.confirm(ids, clock.nowMillis()) }
    override suspend fun discard(ids: List<String>) { val now = clock.nowMillis(); ids.forEach { recs.setDeleted(it, now, now) } }
}

@Singleton
class RoomSavedFilterRepository @Inject constructor(
    private val db: AppDatabase,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val deviceId: DeviceId,
) : SavedFilterRepository {
    private val dao get() = db.miscDao()

    private fun SavedFilterEntity.toModel() = SavedFilter(SyncMeta(id, createdAt, updatedAt, deletedAt, deviceId), name, filterJson)

    override fun observeAll(): Flow<List<SavedFilter>> = dao.observeSavedFilters().map { l -> l.map { it.toModel() } }

    override suspend fun save(name: String, filterJson: String): SavedFilter {
        val now = clock.nowMillis()
        val e = SavedFilterEntity(ids.newId(), now, now, null, deviceId.value, name.trim(), filterJson)
        dao.upsert(e)
        return e.toModel()
    }

    override suspend fun delete(id: String) = dao.softDeleteSavedFilter(id, clock.nowMillis())
}
