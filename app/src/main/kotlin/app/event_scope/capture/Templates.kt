package app.event_scope.capture

import android.content.Context
import app.event_scope.core.model.*
import app.event_scope.dashboard.addSuggestions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class TemplateField(
    val key: String, val name: String, val type: String,
    val required: Boolean = false, val scale: Int? = null, val unit: String? = null, val decimals: Int? = null,
    val options: List<String> = emptyList(), val defaultOption: String? = null,
)

@Serializable
data class Template(
    val key: String, val name: String, val description: String = "", val mode: String,
    val quickLog: Boolean = false, val fields: List<TemplateField> = emptyList(),
)

/**
 * Starter content ships as JSON assets (never in code), one folder per language. Installing a template creates an
 * ordinary event type; nothing about it is special afterwards.
 */
@Singleton
class TemplateInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val definitions: DefinitionRepository,
    private val ids: IdGenerator,
    private val clock: Clock,
    private val device: app.event_scope.core.data.DeviceId,
    private val dashboards: DashboardRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun available(): List<Template> {
        val lang = if (Locale.getDefault().language == "es") "es" else "en"
        val dir = "templates/$lang"
        return (context.assets.list(dir) ?: emptyArray()).sorted().mapNotNull { f ->
            runCatching { json.decodeFromString(Template.serializer(), context.assets.open("$dir/$f").bufferedReader().use { it.readText() }) }.getOrNull()
        }
    }

    /** Creates the chosen templates, skipping any whose key already exists. Returns how many were created. */
    suspend fun install(templates: List<Template>): Int {
        var created = 0
        for ((order, t) in templates.withIndex()) {
            if (definitions.getDefinitionByKey(t.key) != null) continue
            val now = clock.nowMillis()
            fun meta() = SyncMeta(ids.newId(), now, now, null, device.value)
            val def = EventDefinition(meta(), null, t.key, t.name, t.description, mode = EventMode.valueOf(t.mode), quickLog = t.quickLog, sortOrder = order)
            val fields = ArrayList<FieldDefinition>()
            val options = ArrayList<FieldOption>()
            t.fields.forEachIndexed { i, tf ->
                val type = FieldType.valueOf(tf.type)
                val fieldMeta = meta()
                val opts = tf.options.mapIndexed { j, label -> FieldOption(meta(), fieldMeta.id, label, sortOrder = j) }
                options += opts
                val default = tf.defaultOption?.let { label -> opts.firstOrNull { it.label == label } }
                    ?.let { FieldDefaults.encode(listOf(FieldValue(fieldMeta.id, optionId = it.meta.id))) }
                fields += FieldDefinition(
                    fieldMeta, def.meta.id, tf.key, tf.name, type, required = tf.required, defaultJson = default,
                    config = FieldConfig(scale = tf.scale, unit = tf.unit, decimals = tf.decimals), displayOrder = i,
                )
            }
            definitions.saveDefinition(def, fields, options)
            // templates also create a starter dashboard: the first two ready-made widgets of each type
            dashboards.addSuggestions(context, ids, clock, device.value, def.name, SuggestedWidgets.forDefinition(def, fields).take(2))
            created++
        }
        return created
    }
}
