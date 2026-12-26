package app.event_scope.core.model

fun meta(id: String = "id") = SyncMeta(id, 0, 0, null, "dev")

fun def(mode: EventMode = EventMode.DURATION, quick: Boolean = false) =
    EventDefinition(meta("d"), null, "sleep", "Sleep", mode = mode, quickLog = quick)

fun field(id: String, type: FieldType, required: Boolean = false, default: String? = null, config: FieldConfig = FieldConfig(), archived: Boolean = false) =
    FieldDefinition(meta(id), "d", id, id, type, required = required, defaultJson = default, config = config, archived = archived)

fun rec(start: Long = 1000, end: Long? = 2000, vararg v: FieldValue) =
    EventRecord(meta("r"), "d", start, end, "UTC", values = v.toList())
