package com.corejbh.shadowcore.wallet

/**
 * The restore-height picker's choices, derived from [RestoreHeights].
 *
 * The table in RestoreHeights is generated and stays untouched; this object only
 * reads its keys, so the picker can never offer a month the table does not have
 * (or a future one that would start scanning past the wallet's first block).
 */
object RestorePlan {
    private val keys: List<String> by lazy { RestoreHeights.monthKeys() }

    fun years(): List<Int> = keys.mapNotNull { it.substringBefore('-').toIntOrNull() }.distinct()

    fun months(year: Int): List<Int> =
        keys.filter { it.startsWith("$year-") }.mapNotNull { it.substringAfter('-').toIntOrNull() }

    fun latest(): Pair<Int, Int> {
        val last = keys.lastOrNull() ?: "2016-01"
        return (last.substringBefore('-').toIntOrNull() ?: 2016) to
            (last.substringAfter('-').toIntOrNull() ?: 1)
    }

    fun clamp(year: Int, month: Int): Pair<Int, Int> {
        val years = years()
        val safeYear = year.coerceIn(years.firstOrNull() ?: 2016, years.lastOrNull() ?: year)
        val months = months(safeYear)
        if (months.isEmpty()) return latest()
        return safeYear to month.coerceIn(months.first(), months.last())
    }

    /** First block of the month, minus one day of margin. */
    fun height(year: Int, month: Int): Long =
        RestoreHeights.withMargin(RestoreHeights.forMonth(year, month))

    fun label(year: Int, month: Int): String =
        "%04d-%02d \u00B7 %s".format(year, month, com.corejbh.shadowcore.common.Numbers.grouped(height(year, month)))
}
