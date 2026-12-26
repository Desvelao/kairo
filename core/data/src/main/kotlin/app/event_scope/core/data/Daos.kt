package app.event_scope.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category WHERE deletedAt IS NULL ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: CategoryEntity)
}

@Dao
interface DefinitionDao {
    @Query("SELECT * FROM event_definition WHERE deletedAt IS NULL AND (:includeArchived OR archived = 0) ORDER BY sortOrder, name")
    fun observeAll(includeArchived: Boolean): Flow<List<EventDefinitionEntity>>
    @Query("SELECT * FROM event_definition WHERE id IN (:ids)") suspend fun getMany(ids: List<String>): List<EventDefinitionEntity>
    @Query("SELECT * FROM event_definition WHERE id = :id AND deletedAt IS NULL") suspend fun get(id: String): EventDefinitionEntity?
    @Query("SELECT * FROM event_definition WHERE `key` = :key AND deletedAt IS NULL") suspend fun getByKey(key: String): EventDefinitionEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: EventDefinitionEntity)
    @Query("UPDATE event_definition SET deletedAt = :now, updatedAt = :now WHERE id = :id") suspend fun softDelete(id: String, now: Long)

    @Query("SELECT * FROM field_definition WHERE definitionId = :definitionId AND deletedAt IS NULL AND (:includeArchived OR archived = 0) ORDER BY displayOrder")
    suspend fun fields(definitionId: String, includeArchived: Boolean): List<FieldDefinitionEntity>
    @Query("SELECT * FROM field_definition WHERE id = :id") suspend fun getField(id: String): FieldDefinitionEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertField(e: FieldDefinitionEntity)
    @Query("UPDATE field_definition SET deletedAt = :now, updatedAt = :now WHERE definitionId = :definitionId") suspend fun softDeleteFields(definitionId: String, now: Long)

    @Query("SELECT * FROM field_option WHERE fieldId = :fieldId AND deletedAt IS NULL ORDER BY sortOrder")
    suspend fun options(fieldId: String): List<FieldOptionEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOption(e: FieldOptionEntity)

    @Query("SELECT COUNT(*) FROM field_value WHERE fieldId = :fieldId AND deletedAt IS NULL") suspend fun valueCount(fieldId: String): Int
}

data class RecordTagRow(val recordId: String, val tagId: String)

/** The few columns the analytics engine needs, so 100,000 rows are cheap to read. */
data class RecordLite(val id: String, val definitionId: String, val startAt: Long, val endAt: Long?, val startZone: String)

@Dao
interface RecordDao {
    @Query("SELECT * FROM event_record WHERE deletedAt IS NULL AND reviewState = 'CONFIRMED' AND (:definitionId IS NULL OR definitionId = :definitionId) ORDER BY startAt DESC LIMIT :limit")
    fun observe(definitionId: String?, limit: Int): Flow<List<EventRecordEntity>>
    @Query("SELECT * FROM event_record WHERE deletedAt IS NULL AND reviewState = 'CONFIRMED' AND endAt IS NULL AND definitionId IN (SELECT id FROM event_definition WHERE mode = 'DURATION') ORDER BY startAt")
    fun observeRunning(): Flow<List<EventRecordEntity>>
    @Query("SELECT * FROM event_record WHERE id = :id AND deletedAt IS NULL") suspend fun get(id: String): EventRecordEntity?
    @Query("SELECT * FROM event_record WHERE source = :source AND externalId = :externalId") suspend fun getByExternal(source: String, externalId: String): EventRecordEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: EventRecordEntity)
    @Query("UPDATE event_record SET deletedAt = :at, updatedAt = :now WHERE id = :id") suspend fun setDeleted(id: String, at: Long?, now: Long)
    @Query("SELECT * FROM event_record WHERE deletedAt IS NULL AND reviewState = 'PENDING' ORDER BY source, startAt DESC") fun observePending(): Flow<List<EventRecordEntity>>
    @Query("SELECT COUNT(*) FROM event_record WHERE deletedAt IS NULL AND reviewState = 'PENDING'") fun observePendingCount(): Flow<Int>
    @Query("UPDATE event_record SET reviewState = 'CONFIRMED', updatedAt = :now WHERE id IN (:ids) AND reviewState = 'PENDING'") suspend fun confirm(ids: List<String>, now: Long)
    @RawQuery suspend fun rawPage(q: SupportSQLiteQuery): List<EventRecordEntity>
    @RawQuery suspend fun rawCount(q: SupportSQLiteQuery): Int
    @Query("SELECT COALESCE(MAX(updatedAt), 0) FROM event_record") fun observeLastChange(): Flow<Long>
    @Query("SELECT COUNT(*) FROM event_record WHERE definitionId = :definitionId AND deletedAt IS NULL") suspend fun count(definitionId: String): Int
    @Query("SELECT COUNT(*) FROM event_record WHERE definitionId = :definitionId AND deletedAt IS NULL AND reviewState = 'CONFIRMED' AND startAt >= :from AND startAt < :to")
    suspend fun countInRange(definitionId: String, from: Long, to: Long): Int
    @Query("SELECT * FROM event_record WHERE definitionId = :definitionId AND deletedAt IS NULL AND reviewState = 'CONFIRMED' AND endAt IS NULL AND definitionId IN (SELECT id FROM event_definition WHERE mode = 'DURATION') ORDER BY startAt")
    suspend fun running(definitionId: String): List<EventRecordEntity>

    @Query("SELECT * FROM event_record WHERE deletedAt IS NULL AND reviewState = 'CONFIRMED' AND definitionId IN (:ids) AND (:to IS NULL OR startAt < :to) AND (endAt IS NULL OR :from IS NULL OR endAt > :from)")
    suspend fun candidates(ids: List<String>, from: Long?, to: Long?): List<EventRecordEntity>
    @Query("SELECT id, definitionId, startAt, endAt, startZone FROM event_record WHERE deletedAt IS NULL AND reviewState = 'CONFIRMED' AND definitionId IN (:ids) AND (:to IS NULL OR startAt < :to) AND (endAt IS NULL OR :from IS NULL OR endAt > :from)")
    suspend fun lite(ids: List<String>, from: Long?, to: Long?): List<RecordLite>
    @Query("SELECT v.* FROM field_value v JOIN event_record r ON r.id = v.recordId WHERE v.deletedAt IS NULL AND v.fieldId IN (:fieldIds) AND r.deletedAt IS NULL AND r.reviewState = 'CONFIRMED' AND r.definitionId IN (:ids) AND (:to IS NULL OR r.startAt < :to) AND (r.endAt IS NULL OR :from IS NULL OR r.endAt > :from)")
    suspend fun valuesJoin(ids: List<String>, fieldIds: Set<String>, from: Long?, to: Long?): List<FieldValueEntity>
    @Query("SELECT t.recordId AS recordId, t.tagId AS tagId FROM record_tag t JOIN event_record r ON r.id = t.recordId WHERE t.deletedAt IS NULL AND r.deletedAt IS NULL AND r.reviewState = 'CONFIRMED' AND r.definitionId IN (:ids) AND (:to IS NULL OR r.startAt < :to) AND (r.endAt IS NULL OR :from IS NULL OR r.endAt > :from)")
    suspend fun tagsJoin(ids: List<String>, from: Long?, to: Long?): List<RecordTagRow>
    @Query("SELECT * FROM field_value WHERE recordId IN (:recordIds) AND deletedAt IS NULL") suspend fun valuesFor(recordIds: List<String>): List<FieldValueEntity>
    @Query("SELECT recordId, tagId FROM record_tag WHERE recordId IN (:recordIds) AND deletedAt IS NULL") suspend fun tagsFor(recordIds: List<String>): List<RecordTagRow>

    @Query("SELECT * FROM field_value WHERE recordId = :recordId AND deletedAt IS NULL") suspend fun values(recordId: String): List<FieldValueEntity>
    @Query("DELETE FROM field_value WHERE recordId = :recordId") suspend fun clearValues(recordId: String)
    @Insert suspend fun insertValues(values: List<FieldValueEntity>)

    @Query("SELECT tagId FROM record_tag WHERE recordId = :recordId AND deletedAt IS NULL") suspend fun tagIds(recordId: String): List<String>
    @Query("DELETE FROM record_tag WHERE recordId = :recordId") suspend fun clearTags(recordId: String)
    @Insert suspend fun insertTags(tags: List<RecordTagEntity>)

    @Transaction
    suspend fun replaceChildren(recordId: String, values: List<FieldValueEntity>, tags: List<RecordTagEntity>) {
        clearValues(recordId); insertValues(values); clearTags(recordId); insertTags(tags)
    }
}

/** Simple DAOs for tables whose repositories arrive in later phases. */
@Dao
interface MiscDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: TagEntity)
    @Query("SELECT * FROM tag WHERE deletedAt IS NULL ORDER BY name") fun observeTags(): Flow<List<TagEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: SavedFilterEntity)
    @Query("SELECT * FROM saved_filter WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE") fun observeSavedFilters(): Flow<List<SavedFilterEntity>>
    @Query("UPDATE saved_filter SET deletedAt = :now, updatedAt = :now WHERE id = :id") suspend fun softDeleteSavedFilter(id: String, now: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: GoalEntity)
    @Query("SELECT * FROM goal WHERE deletedAt IS NULL") fun observeGoals(): Flow<List<GoalEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: ReminderEntity)
    @Query("SELECT * FROM reminder WHERE deletedAt IS NULL") fun observeReminders(): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminder WHERE definitionId = :definitionId AND deletedAt IS NULL LIMIT 1") suspend fun reminderFor(definitionId: String): ReminderEntity?
    @Query("SELECT * FROM reminder WHERE id = :id AND deletedAt IS NULL") suspend fun reminder(id: String): ReminderEntity?
    @Query("UPDATE reminder SET deletedAt = :now, updatedAt = :now WHERE id = :id") suspend fun softDeleteReminder(id: String, now: Long)
    @Query("SELECT * FROM tag WHERE name = :name COLLATE NOCASE AND deletedAt IS NULL LIMIT 1") suspend fun tagByName(name: String): TagEntity?
    @Query("SELECT * FROM tag WHERE id IN (:ids) AND deletedAt IS NULL ORDER BY name") suspend fun tagsByIds(ids: List<String>): List<TagEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: DashboardEntity)
    @Query("SELECT * FROM dashboard WHERE isDefault = 1 AND deletedAt IS NULL LIMIT 1") fun observeDefaultDashboard(): Flow<DashboardEntity?>
    @Query("SELECT * FROM dashboard WHERE isDefault = 1 AND deletedAt IS NULL LIMIT 1") suspend fun defaultDashboard(): DashboardEntity?
    @Query("SELECT * FROM dashboard WHERE deletedAt IS NULL ORDER BY isDefault DESC, createdAt, id") fun observeDashboards(): Flow<List<DashboardEntity>>
    @Query("SELECT * FROM dashboard WHERE deletedAt IS NULL ORDER BY isDefault DESC, createdAt, id") suspend fun dashboards(): List<DashboardEntity>
    @Query("SELECT * FROM dashboard WHERE id = :id AND deletedAt IS NULL") fun observeDashboard(id: String): Flow<DashboardEntity?>
    @Query("SELECT * FROM dashboard WHERE id = :id AND deletedAt IS NULL") suspend fun dashboard(id: String): DashboardEntity?
    @Query("UPDATE dashboard SET isDefault = (id = :id), updatedAt = :now WHERE deletedAt IS NULL AND isDefault != (id = :id)") suspend fun setDefaultDashboard(id: String, now: Long)
    @Query("UPDATE dashboard SET deletedAt = :now, updatedAt = :now, isDefault = 0 WHERE id = :id") suspend fun softDeleteDashboard(id: String, now: Long)
    @Query("UPDATE goal SET deletedAt = :now, updatedAt = :now WHERE dashboardId = :dashboardId AND deletedAt IS NULL") suspend fun softDeleteGoalsOf(dashboardId: String, now: Long)
    @Query("UPDATE widget SET deletedAt = :now, updatedAt = :now WHERE dashboardId = :dashboardId AND deletedAt IS NULL") suspend fun softDeleteWidgetsOf(dashboardId: String, now: Long)
    @Query("SELECT * FROM widget WHERE id = :id AND deletedAt IS NULL") suspend fun widget(id: String): WidgetEntity?
    @Query("UPDATE widget SET deletedAt = :now, updatedAt = :now WHERE id = :id") suspend fun softDeleteWidget(id: String, now: Long)
    @Query("UPDATE widget SET position = :position, updatedAt = :now WHERE id = :id") suspend fun setWidgetPosition(id: String, position: Int, now: Long)
    @Query("SELECT COALESCE(MAX(position), -1) FROM widget WHERE dashboardId = :dashboardId AND deletedAt IS NULL") suspend fun maxPosition(dashboardId: String): Int
    @Query("SELECT * FROM goal WHERE id = :id AND deletedAt IS NULL") suspend fun goal(id: String): GoalEntity?
    @Query("UPDATE goal SET deletedAt = :now, updatedAt = :now WHERE id = :id") suspend fun softDeleteGoal(id: String, now: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: WidgetEntity)
    @Query("SELECT * FROM widget WHERE dashboardId = :dashboardId AND deletedAt IS NULL ORDER BY position") fun observeWidgets(dashboardId: String): Flow<List<WidgetEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: AppSettingEntity)
    @Query("SELECT * FROM app_setting WHERE `key` = :key") suspend fun setting(key: String): AppSettingEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: IngestSourceEntity)
    @Query("SELECT * FROM ingest_source WHERE type = :type AND deletedAt IS NULL LIMIT 1") suspend fun sourceByType(type: String): IngestSourceEntity?
    @Query("SELECT * FROM ingest_source WHERE deletedAt IS NULL") fun observeIngestSources(): Flow<List<IngestSourceEntity>>
    @Query("SELECT * FROM api_caller WHERE packageName = :pkg AND deletedAt IS NULL LIMIT 1") suspend fun callerByPackage(pkg: String): ApiCallerEntity?
    @Query("SELECT * FROM api_caller WHERE deletedAt IS NULL ORDER BY packageName") fun observeCallers(): Flow<List<ApiCallerEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: ApiCallerEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: IngestLogEntity)
    @Query("SELECT * FROM ingest_log WHERE deletedAt IS NULL ORDER BY receivedAt DESC, id DESC LIMIT :limit") fun observeLog(limit: Int): Flow<List<IngestLogEntity>>
    @Query("UPDATE ingest_log SET deletedAt = :now, updatedAt = :now WHERE deletedAt IS NULL") suspend fun softDeleteLog(now: Long)
}
