// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Listing.kt - which elements of a folder are shown, in which order, and how the mouse selects them
 *
 * Pure functions: no state and no I/O.
 */
package io.github.thamichele.smbcommander.desktop

import io.github.thamichele.smbcommander.core.FolderScan
import io.github.thamichele.smbcommander.core.NaturalOrder
import io.github.thamichele.smbcommander.core.RemoteEntry
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** The columns a list can be sorted by. */
enum class SortBy { Name, Size, Modified }

/** The order of a list. */
data class Sorting(val by: SortBy = SortBy.Name, val isDescending: Boolean = false) {
    /**
     * toggled() - the order after a click on a column
     * @param column the column
     *
     * Return: the other direction on the same column, or the first direction of a new one.
     */
    fun toggled(column: SortBy) = if (column == by) copy(isDescending = !isDescending) else Sorting(column)
}

object Listing {
    private const val UNIT = 1024.0

    /* Set by hand: the Java bundled with the app has no data for the Italian language. */
    private val SYMBOLS = DecimalFormatSymbols(Locale.ROOT).apply { decimalSeparator = ',' }
    private val UNITS = listOf("KB", "MB", "GB", "TB")

    /**
     * shown() - the rows of a folder
     * @param entries what the folder holds
     * @param filter text the names must contain; blank shows everything
     * @param sorting the order; folders always come first
     *
     * Return: the rows, without hidden and system elements.
     */
    fun shown(entries: List<RemoteEntry>, filter: String, sorting: Sorting): List<RemoteEntry> {
        val byName = compareBy<RemoteEntry, String>(NaturalOrder) { it.name }
        val byColumn = when (sorting.by) {
            SortBy.Name -> byName
            SortBy.Size -> compareBy<RemoteEntry> { it.size }.then(byName)
            SortBy.Modified -> compareBy<RemoteEntry> { it.modified }.then(byName)
        }
        val order = if (sorting.isDescending) byColumn.reversed() else byColumn
        val needle = filter.trim()
        return entries
            .filter { !FolderScan.isHidden(it.name) && it.name.contains(needle, ignoreCase = true) }
            .sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.then(order))
    }

    /**
     * select() - the selection after a click
     * @param rows paths of the rows, in order
     * @param selected paths selected now
     * @param anchor the row a range starts from, or null
     * @param clicked the row clicked
     * @param isCtrl Ctrl is down: adds or takes away one row
     * @param isShift Shift is down: selects from [anchor] to [clicked]
     *
     * Return: the new selection.
     */
    fun select(
        rows: List<String>, selected: Set<String>, anchor: String?, clicked: String, isCtrl: Boolean, isShift: Boolean,
    ): Set<String> {
        val from = rows.indexOf(anchor)
        val to = rows.indexOf(clicked)
        return when {
            isShift && from >= 0 && to >= 0 -> rows.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
            isCtrl -> if (clicked in selected) selected - clicked else selected + clicked
            else -> setOf(clicked)
        }
    }

    /**
     * size() - a size in words
     * @param bytes the size
     *
     * Return: such as "12 byte" or "3,4 MB".
     */
    fun size(bytes: Long): String {
        if (bytes < UNIT) return "$bytes byte"
        var value = bytes / UNIT
        var unit = 0
        while (value >= UNIT && unit < UNITS.lastIndex) {
            value /= UNIT
            unit++
        }
        return DecimalFormat("#.#", SYMBOLS).format(value) + " " + UNITS[unit]
    }
}
