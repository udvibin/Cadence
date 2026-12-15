package com.cadence.app.domain

/**
 * Search matcher & ranker for installed apps:
 * Guarantees exact/prefix label matches appear first (e.g. "x" -> "X" #1; "swi" -> "Swiggy" before "Smart Switch").
 */
object AppSearchMatcher {

    private val WORD_DELIMITERS = charArrayOf(' ', '-', '_', '.', ':', '/', '(', ')')

    fun filterAndRank(
        apps: List<InstalledAppInfo>,
        query: String,
        priorityPackages: Set<String> = emptySet()
    ): List<InstalledAppInfo> {
        val q = query.trim()
        if (q.isEmpty()) {
            if (priorityPackages.isEmpty()) {
                return apps.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            }
            return apps.sortedWith(
                compareByDescending<InstalledAppInfo> { it.packageName in priorityPackages }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
            )
        }

        val allowPackageMatch = q.length >= 3
        val scored = ArrayList<Pair<InstalledAppInfo, Int>>(apps.size.coerceAtMost(32))
        for (app in apps) {
            val rank = matchRank(app.label, app.packageName, q, allowPackageMatch)
            if (rank != Int.MAX_VALUE) {
                scored.add(app to rank)
            }
        }
        scored.sortWith(
            compareBy<Pair<InstalledAppInfo, Int>> { it.second }
                .thenBy { it.first.label.length }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.label }
        )
        return scored.map { it.first }
    }

    internal fun matchRank(
        label: String,
        packageName: String,
        query: String,
        allowPackageMatch: Boolean = query.length >= 3
    ): Int {
        if (label.equals(query, ignoreCase = true)) return 0
        if (label.startsWith(query, ignoreCase = true)) return 1
        val words = label.split(*WORD_DELIMITERS)
        for (i in 1 until words.size) {
            val w = words[i]
            if (w.isNotEmpty() && w.startsWith(query, ignoreCase = true)) return 2
        }
        if (label.contains(query, ignoreCase = true)) return 3
        if (allowPackageMatch && packageName.contains(query, ignoreCase = true)) return 4
        return Int.MAX_VALUE
    }
}
