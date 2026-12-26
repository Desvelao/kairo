package app.event_scope.core.analytics

/** Order of one group-by key: numbers numerically, "(none)" last, everything else as text (time keys sort correctly as text). */
object KeyOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int = when {
        a == b -> 0
        a == AnalyticsEngineImpl.NONE -> 1
        b == AnalyticsEngineImpl.NONE -> -1
        else -> {
            val x = a.toDoubleOrNull()
            val y = b.toDoubleOrNull()
            if (x != null && y != null) x.compareTo(y) else a.compareTo(b)
        }
    }
}
