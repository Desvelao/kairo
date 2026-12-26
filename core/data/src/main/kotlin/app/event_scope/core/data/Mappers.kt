package app.event_scope.core.data

import app.event_scope.core.model.*
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun meta(id: String, c: Long, u: Long, d: Long?, dev: String) = SyncMeta(id, c, u, d, dev)

internal fun CategoryEntity.toModel() = Category(meta(id, createdAt, updatedAt, deletedAt, deviceId), name, colour, icon, sortOrder)
internal fun Category.toEntity() = CategoryEntity(meta.id, meta.createdAt, meta.updatedAt, meta.deletedAt, meta.deviceId, name, colour, icon, sortOrder)

internal fun EventDefinitionEntity.toModel() = EventDefinition(
    meta(id, createdAt, updatedAt, deletedAt, deviceId), categoryId, key, name, description, icon, colour,
    EventMode.valueOf(mode), quickLog, archived, sortOrder,
)
internal fun EventDefinition.toEntity() = EventDefinitionEntity(
    meta.id, meta.createdAt, meta.updatedAt, meta.deletedAt, meta.deviceId,
    categoryId, key, name, description, icon, colour, mode.name, quickLog, archived, sortOrder,
)

internal fun FieldDefinitionEntity.toModel() = FieldDefinition(
    meta(id, createdAt, updatedAt, deletedAt, deviceId), definitionId, key, name, FieldType.valueOf(type), description, required,
    defaultJson, json.decodeFromString(FieldConfig.serializer(), configJson), displayOrder, archived,
)
internal fun FieldDefinition.toEntity() = FieldDefinitionEntity(
    meta.id, meta.createdAt, meta.updatedAt, meta.deletedAt, meta.deviceId, definitionId, key, name, description,
    type.name, required, defaultJson, json.encodeToString(FieldConfig.serializer(), config), displayOrder, archived,
)

internal fun FieldOptionEntity.toModel() = FieldOption(meta(id, createdAt, updatedAt, deletedAt, deviceId), fieldId, label, colour, sortOrder, archived)
internal fun FieldOption.toEntity() = FieldOptionEntity(meta.id, meta.createdAt, meta.updatedAt, meta.deletedAt, meta.deviceId, fieldId, label, colour, sortOrder, archived)

internal fun EventRecordEntity.toModel(values: List<FieldValue>, tagIds: Set<String>) = EventRecord(
    meta(id, createdAt, updatedAt, deletedAt, deviceId), definitionId, startAt, endAt, startZone, endZone, notes,
    SourceKind.valueOf(source), externalId, ReviewState.valueOf(reviewState), userEdited, values, tagIds,
)
internal fun EventRecord.toEntity() = EventRecordEntity(
    meta.id, meta.createdAt, meta.updatedAt, meta.deletedAt, meta.deviceId, definitionId, startAt, endAt, startZone, endZone,
    notes, source.name, externalId, reviewState.name, userEdited,
)

internal fun FieldValueEntity.toModel() = FieldValue(fieldId, valueNum, valueText, valueBool, optionId)
