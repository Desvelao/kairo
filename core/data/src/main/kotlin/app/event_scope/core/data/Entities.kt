package app.event_scope.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Every table carries the sync columns: id (UUIDv7), createdAt, updatedAt, deletedAt, deviceId.
// No foreign keys: rows are soft-deleted and may arrive out of order from a future sync.

@Entity(tableName = "category")
data class CategoryEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val name: String, val colour: Int, val icon: String, val sortOrder: Int,
)

@Entity(tableName = "event_definition", indices = [Index("categoryId"), Index("key")])
data class EventDefinitionEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val categoryId: String?, val key: String, val name: String, val description: String, val icon: String, val colour: Int,
    val mode: String, val quickLog: Boolean, val archived: Boolean, val sortOrder: Int,
)

@Entity(tableName = "field_definition", indices = [Index("definitionId")])
data class FieldDefinitionEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val definitionId: String, val key: String, val name: String, val description: String, val type: String,
    val required: Boolean, val defaultJson: String?, val configJson: String, val displayOrder: Int, val archived: Boolean,
)

@Entity(tableName = "field_option", indices = [Index("fieldId")])
data class FieldOptionEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val fieldId: String, val label: String, val colour: Int, val sortOrder: Int, val archived: Boolean,
)

// Room has no partial indexes, so endAt gets a plain index.
@Entity(
    tableName = "event_record",
    indices = [
        Index("definitionId", "startAt"), Index("startAt"), Index("endAt"),
        Index("source", "externalId", unique = true), Index("reviewState"),
    ],
)
data class EventRecordEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val definitionId: String, val startAt: Long, val endAt: Long?, val startZone: String, val endZone: String?,
    val notes: String, val source: String, val externalId: String?, val reviewState: String, val userEdited: Boolean,
)

@Entity(tableName = "field_value", indices = [Index("recordId"), Index("fieldId", "valueNum"), Index("fieldId", "optionId")])
data class FieldValueEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val recordId: String, val fieldId: String,
    val valueNum: Double?, val valueText: String?, val valueBool: Boolean?, val optionId: String?,
)

@Entity(tableName = "tag", indices = [Index("name", unique = true)])
data class TagEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val name: String,
)

@Entity(tableName = "record_tag", indices = [Index("tagId", "recordId"), Index("recordId")])
data class RecordTagEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val recordId: String, val tagId: String,
)

@Entity(tableName = "goal", indices = [Index("dashboardId")])
data class GoalEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val name: String, val queryJson: String, val period: String, val comparator: String, val target: Double,
    val startDate: String, val active: Boolean,
    @ColumnInfo(defaultValue = "") val dashboardId: String = "",
)

@Entity(tableName = "reminder", indices = [Index("definitionId")])
data class ReminderEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val definitionId: String, val scheduleJson: String, val active: Boolean,
)

@Entity(tableName = "dashboard")
data class DashboardEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val name: String, val isDefault: Boolean, val layoutJson: String, val filtersJson: String,
)

@Entity(tableName = "widget", indices = [Index("dashboardId")])
data class WidgetEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val dashboardId: String, val title: String, val vizType: String, val queryJson: String, val appearanceJson: String,
    val size: String, val position: Int, val schemaVersion: Int,
)

@Entity(tableName = "app_setting", indices = [Index("key", unique = true)])
data class AppSettingEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val key: String, val value: String,
)

@Entity(tableName = "ingest_source", indices = [Index("type")])
data class IngestSourceEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val type: String, val name: String, val configJson: String, val trusted: Boolean, val paused: Boolean, val cursor: String?,
)

@Entity(tableName = "api_caller", indices = [Index("packageName")])
data class ApiCallerEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val packageName: String, val signingCertHash: String, val approvedAt: Long?, val revokedAt: Long?,
)

@Entity(tableName = "ingest_log", indices = [Index("sourceId", "receivedAt")])
data class IngestLogEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val sourceId: String, val receivedAt: Long, val outcome: String, val recordId: String?, val error: String?,
)

/** A named set of Events-list filters; [filterJson] is a `SavedFilterCodec` document. */
@Entity(tableName = "saved_filter")
data class SavedFilterEntity(
    @PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val deviceId: String,
    val name: String, val filterJson: String,
)
