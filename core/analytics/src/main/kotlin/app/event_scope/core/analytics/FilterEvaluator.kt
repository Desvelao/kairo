package app.event_scope.core.analytics

import app.event_scope.core.model.FieldValue
import app.event_scope.core.model.FilterNode
import app.event_scope.core.model.FilterOp
import app.event_scope.core.model.FilterTarget

/**
 * Evaluates the filter tree against one record. And([]) is true, Or([]) is false.
 * A field condition matches when ANY value of the field matches; NEQ / NOT_IN match when NO value matches.
 */
internal object FilterEvaluator {
    fun matches(node: FilterNode?, r: EngineRecord): Boolean = when (node) {
        null -> true
        is FilterNode.And -> node.children.all { matches(it, r) }
        is FilterNode.Or -> node.children.any { matches(it, r) }
        is FilterNode.Condition -> condition(node, r)
    }

    private fun condition(c: FilterNode.Condition, r: EngineRecord): Boolean = when (val t = c.target) {
        is FilterTarget.Field -> field(c.op, r.values.filter { it.fieldId == t.fieldId }, c.values)
        FilterTarget.Tag -> set(c.op, r.tagIds, c.values)
        FilterTarget.Category -> set(c.op, listOfNotNull(r.categoryId), c.values)
        FilterTarget.Status -> set(c.op, listOf(if (r.isInProgress) "IN_PROGRESS" else "COMPLETED"), c.values)
    }

    private fun set(op: FilterOp, have: Collection<String>, want: List<String>): Boolean = when (op) {
        FilterOp.EQ -> want.firstOrNull() in have
        FilterOp.NEQ -> want.firstOrNull() !in have
        FilterOp.IN -> have.any { it in want }
        FilterOp.NOT_IN -> have.none { it in want }
        FilterOp.CONTAINS -> want.firstOrNull()?.let { w -> have.any { it.contains(w, ignoreCase = true) } } ?: false
        FilterOp.IS_EMPTY -> have.isEmpty()
        FilterOp.IS_NOT_EMPTY -> have.isNotEmpty()
        else -> false
    }

    private fun field(op: FilterOp, vs: List<FieldValue>, want: List<String>): Boolean {
        val first = want.firstOrNull()
        return when (op) {
            FilterOp.IS_EMPTY -> vs.isEmpty()
            FilterOp.IS_NOT_EMPTY -> vs.isNotEmpty()
            FilterOp.EQ -> first != null && vs.any { compare(it, first) == 0 }
            FilterOp.NEQ -> first == null || vs.none { compare(it, first) == 0 }
            FilterOp.GT -> first != null && vs.any { (compare(it, first) ?: 0) > 0 }
            FilterOp.GTE -> first != null && vs.any { (compare(it, first) ?: -1) >= 0 }
            FilterOp.LT -> first != null && vs.any { (compare(it, first) ?: 0) < 0 }
            FilterOp.LTE -> first != null && vs.any { (compare(it, first) ?: 1) <= 0 }
            FilterOp.IN -> vs.any { v -> want.any { compare(v, it) == 0 } }
            FilterOp.NOT_IN -> vs.none { v -> want.any { compare(v, it) == 0 } }
            FilterOp.CONTAINS -> first != null && vs.any { v ->
                (v.text?.contains(first, ignoreCase = true) ?: false) || v.optionId == first
            }
        }
    }

    /** Compares a stored value with a filter operand; null when they are not comparable (e.g. "abc" against a number). */
    private fun compare(v: FieldValue, s: String): Int? {
        val num = v.num; val text = v.text; val bool = v.bool; val option = v.optionId
        return when {
            num != null -> s.toDoubleOrNull()?.let { num.compareTo(it) }
            text != null -> text.compareTo(s)
            bool != null -> s.toBooleanStrictOrNull()?.let { bool.compareTo(it) }
            option != null -> if (option == s) 0 else option.compareTo(s)
            else -> null
        }
    }
}
