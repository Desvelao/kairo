package app.event_scope.core.analytics

import app.event_scope.core.model.*

/** Every custom field a query reads: measures, group-by dimensions and filter conditions. */
fun referencedFields(q: AnalyticsQuery): Set<String> {
    val out = HashSet<String>()
    q.measures.forEach { (it.value as? ValueRef.FieldValueRef)?.let { v -> out += v.fieldId } }
    q.groupBy.forEach {
        when (it) {
            is Dimension.SelectOption -> out += it.fieldId
            is Dimension.NumericRange -> out += it.fieldId
            else -> Unit
        }
    }
    fun walk(n: FilterNode?) {
        when (n) {
            is FilterNode.And -> n.children.forEach(::walk)
            is FilterNode.Or -> n.children.forEach(::walk)
            is FilterNode.Condition -> (n.target as? FilterTarget.Field)?.let { out += it.fieldId }
            null -> Unit
        }
    }
    walk(q.filter)
    return out
}

private fun usesTags(n: FilterNode?): Boolean = when (n) {
    is FilterNode.And -> n.children.any(::usesTags)
    is FilterNode.Or -> n.children.any(::usesTags)
    is FilterNode.Condition -> n.target == FilterTarget.Tag
    null -> false
}

/** What the source has to load for this query; a plain count needs neither values nor tags. */
fun needsOf(q: AnalyticsQuery) = Needs(referencedFields(q), tags = Dimension.Tag in q.groupBy || usesTags(q.filter))
