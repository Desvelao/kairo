package app.event_scope.core.model

/** Pure rules for changing definitions and validating records. */
object DefinitionRules {
    /** Mode is locked once the type has records. */
    fun canChangeMode(recordCount: Int) = recordCount == 0

    /** Field type is locked once any record has a value for it. */
    fun canChangeFieldType(valueCount: Int) = valueCount == 0

    /**
     * The config to save for a field edited in a form that only offers [scale] and [unit]. Everything else the stored
     * field has (decimals, limits, labels) is kept, unless its type changed: those settings belong to the old type.
     */
    fun editedConfig(old: FieldDefinition?, type: FieldType, scale: Int, unit: String): FieldConfig =
        (old?.takeIf { it.type == type }?.config ?: FieldConfig()).copy(
            scale = scale.takeIf { type == FieldType.RATING },
            unit = unit.takeIf { it.isNotBlank() && type == FieldType.NUMBER },
        )

    /** A type can be quick-log only if every required field has a default. */
    fun canBeQuickLog(fields: List<FieldDefinition>) =
        fields.filter { !it.archived && it.required }.all { it.defaultJson != null }

    /** Checks a change to an existing definition against the stored state. */
    fun validateChange(
        old: EventDefinition,
        new: EventDefinition,
        recordCount: Int,
        oldFields: List<FieldDefinition>,
        newFields: List<FieldDefinition>,
        valueCountByField: Map<String, Int>,
    ): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        if (old.mode != new.mode && !canChangeMode(recordCount)) errors += ValidationError("mode_locked")
        val oldById = oldFields.associateBy { it.meta.id }
        for (f in newFields) {
            val prev = oldById[f.meta.id] ?: continue
            if (prev.type != f.type && !canChangeFieldType(valueCountByField[f.meta.id] ?: 0)) {
                errors += ValidationError("type_locked", f.meta.id)
            }
        }
        // Removing a field archives it: a field missing from the new list is an error, callers must archive.
        for (prev in oldFields) if (newFields.none { it.meta.id == prev.meta.id }) {
            errors += ValidationError("field_removed_use_archive", prev.meta.id)
        }
        if (new.quickLog && !canBeQuickLog(newFields)) errors += ValidationError("quick_log_needs_defaults")
        return errors
    }

    /**
     * Validates a record for new or edited data. [activeOptionIds] are the non-archived options per field;
     * options already stored on [previous] stay valid.
     */
    fun validateRecord(
        definition: EventDefinition,
        fields: List<FieldDefinition>,
        record: EventRecord,
        activeOptionIds: Map<String, Set<String>> = emptyMap(),
        previous: EventRecord? = null,
    ): List<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        if (record.endAt != null && record.endAt < record.startAt) errors += ValidationError("end_before_start")
        if (definition.mode == EventMode.POINT && record.endAt != null) errors += ValidationError("point_has_end")
        val byField = record.values.groupBy { it.fieldId }
        val fieldsById = fields.associateBy { it.meta.id }
        for (id in byField.keys) if (id !in fieldsById) errors += ValidationError("unknown_field", id)
        for (f in fields) {
            if (f.archived) continue
            val values = byField[f.meta.id].orEmpty()
            if (f.required && values.isEmpty()) errors += ValidationError("required", f.meta.id)
            if (f.type != FieldType.MULTI_SELECT && values.size > 1) errors += ValidationError("too_many_values", f.meta.id)
            for (v in values) errors += validateValue(f, v, activeOptionIds[f.meta.id], previous)
        }
        return errors
    }

    private fun validateValue(f: FieldDefinition, v: FieldValue, active: Set<String>?, previous: EventRecord?): List<ValidationError> {
        val bad = { ValidationError("bad_value", f.meta.id) }
        return when (f.type) {
            FieldType.TEXT -> if (v.text == null) listOf(bad()) else
                if (f.config.maxLength != null && v.text.length > f.config.maxLength) listOf(ValidationError("too_long", f.meta.id)) else emptyList()
            FieldType.NUMBER, FieldType.DURATION -> {
                val n = v.num ?: return listOf(bad())
                if ((f.config.min != null && n < f.config.min) || (f.config.max != null && n > f.config.max)) {
                    listOf(ValidationError("out_of_range", f.meta.id))
                } else if (f.type == FieldType.DURATION && n < 0) listOf(ValidationError("out_of_range", f.meta.id))
                else emptyList()
            }
            FieldType.RATING -> {
                val n = v.num ?: return listOf(bad())
                val scale = f.config.scale ?: 5
                if (n < 1 || n > scale || n != n.toLong().toDouble()) listOf(ValidationError("out_of_range", f.meta.id)) else emptyList()
            }
            FieldType.BOOLEAN -> if (v.bool == null) listOf(bad()) else emptyList()
            FieldType.SINGLE_SELECT, FieldType.MULTI_SELECT -> {
                val o = v.optionId ?: return listOf(bad())
                val kept = previous?.values?.any { it.fieldId == f.meta.id && it.optionId == o } == true
                if (active != null && o !in active && !kept) listOf(ValidationError("option_unavailable", f.meta.id)) else emptyList()
            }
        }
    }
}
