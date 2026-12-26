package app.event_scope.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Columns every row carries so it can be merged by a future sync flavor. */
data class SyncMeta(
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
) {
    val isDeleted get() = deletedAt != null
}

enum class EventMode { POINT, DURATION }

enum class FieldType { TEXT, NUMBER, BOOLEAN, SINGLE_SELECT, MULTI_SELECT, RATING, DURATION }

enum class ReviewState { CONFIRMED, PENDING }

enum class SourceKind { FORM, QUICK_LOG, WIDGET, NFC, SHORTCUT, INTENT_API, DEEP_LINK, IMPORT }

data class Category(val meta: SyncMeta, val name: String, val colour: Int, val icon: String, val sortOrder: Int)

data class EventDefinition(
    val meta: SyncMeta,
    val categoryId: String?,
    /** Stable, user-editable key used by automations; independent of [name]. */
    val key: String,
    val name: String,
    val description: String = "",
    val icon: String = "",
    val colour: Int = 0,
    val mode: EventMode,
    val quickLog: Boolean = false,
    val archived: Boolean = false,
    val sortOrder: Int = 0,
)

@Serializable
data class FieldConfig(
    val maxLength: Int? = null,
    val decimals: Int? = null,
    val unit: String? = null,
    val min: Double? = null,
    val max: Double? = null,
    val trueLabel: String? = null,
    val falseLabel: String? = null,
    /** RATING scale: 5 or 10. */
    val scale: Int? = null,
    val displayUnit: String? = null,
)

data class FieldDefinition(
    val meta: SyncMeta,
    val definitionId: String,
    val key: String,
    val name: String,
    val type: FieldType,
    val description: String = "",
    val required: Boolean = false,
    /** Default as JSON text, or null when there is none. */
    val defaultJson: String? = null,
    val config: FieldConfig = FieldConfig(),
    val displayOrder: Int = 0,
    val archived: Boolean = false,
)

data class FieldOption(
    val meta: SyncMeta,
    val fieldId: String,
    val label: String,
    val colour: Int = 0,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
)

/** One stored value: exactly one typed slot is non-null. MULTI_SELECT uses one [FieldValue] per chosen option. */
data class FieldValue(
    val fieldId: String,
    val num: Double? = null,
    val text: String? = null,
    val bool: Boolean? = null,
    val optionId: String? = null,
) {
    init {
        val set = listOf(num != null, text != null, bool != null, optionId != null).count { it }
        require(set == 1) { "Exactly one value column must be non-null (got $set) for field $fieldId" }
    }
}

data class EventRecord(
    val meta: SyncMeta,
    val definitionId: String,
    val startAt: Long,
    /** Null on a DURATION record means IN_PROGRESS; status is derived, never stored. */
    val endAt: Long? = null,
    val startZone: String,
    val endZone: String? = null,
    val notes: String = "",
    val source: SourceKind = SourceKind.FORM,
    val externalId: String? = null,
    val reviewState: ReviewState = ReviewState.CONFIRMED,
    val userEdited: Boolean = false,
    val values: List<FieldValue> = emptyList(),
    val tagIds: Set<String> = emptySet(),
) {
    val inProgress get() = endAt == null
}

data class Tag(val meta: SyncMeta, val name: String)

enum class Period { DAY, WEEK, MONTH }

enum class Comparator { AT_LEAST, AT_MOST, EQUALS }

data class Goal(
    val meta: SyncMeta,
    val name: String,
    val query: AnalyticsQuery,
    val period: Period,
    val comparator: Comparator,
    val target: Double,
    /** ISO local date, e.g. 2026-12-01. */
    val startDate: String,
    /** The dashboard this goal belongs to; blank or unknown ids fall back to the default dashboard, see [belongsTo]. */
    val dashboardId: String,
    val active: Boolean = true,
) {
    /** True when this goal is shown on [dashboard]: its own, or an orphan (blank or deleted dashboard) on the default one. */
    fun belongsTo(dashboard: Dashboard, allDashboards: List<Dashboard>): Boolean =
        dashboardId == dashboard.meta.id || (dashboard.isDefault && allDashboards.none { it.meta.id == dashboardId })
}

data class Reminder(val meta: SyncMeta, val definitionId: String, val scheduleJson: String, val active: Boolean = true)

data class Dashboard(
    val meta: SyncMeta,
    val name: String,
    val isDefault: Boolean = false,
    val layoutJson: String = "{}",
    val filtersJson: String = "{}",
)

/** New looks are appended: the name is what the database stores. */
enum class VizType { KPI, LINE, BAR, PIE, TABLE, GOAL_RING, HEATMAP, GAUGE }

enum class WidgetSize { S, M, L }

data class Widget(
    val meta: SyncMeta,
    val dashboardId: String,
    val title: String,
    val vizType: VizType,
    val query: AnalyticsQuery,
    val appearanceJson: String = "{}",
    val size: WidgetSize = WidgetSize.M,
    val position: Int = 0,
    val schemaVersion: Int = 1,
)

/** One way into the app: every source builds this and goes through the same validation. */
data class IngestRequest(
    val action: IngestAction = IngestAction.LOG,
    val definitionKey: String,
    val startAt: Long? = null,
    val endAt: Long? = null,
    val zone: String? = null,
    /** Field values as text by field key; the ingestion service parses them per field type. */
    val fields: Map<String, String> = emptyMap(),
    val tags: Set<String> = emptySet(),
    val notes: String = "",
    val source: SourceKind,
    val externalId: String? = null,
)

enum class IngestAction { LOG, START, STOP }

/** A named set of Events-list filters. [filterJson] is a [SavedSearch] document. */
data class SavedFilter(val meta: SyncMeta, val name: String, val filterJson: String)

/** The filter part of the Events screen, stored by name so a search can be reused. Unknown or broken JSON reads as no filter. */
@Serializable
data class SavedSearch(
    val text: String = "",
    val types: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    /** Last N days including today; null is any time. */
    val rangeDays: Int? = null,
    val status: RecordStatus = RecordStatus.ALL,
    val sort: RecordSort = RecordSort.NEWEST,
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        fun fromJson(text: String): SavedSearch = runCatching { json.decodeFromString(serializer(), text) }.getOrDefault(SavedSearch())
    }
}
