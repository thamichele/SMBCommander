// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * ListingTest.kt - tests of the order, the filter and the selection of the list
 */
package io.github.thamichele.smbcommander.desktop

import io.github.thamichele.smbcommander.core.RemoteEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class ListingTest {
    private fun file(name: String, size: Long = 0) = RemoteEntry("s", name, false, size, 0)
    private fun dir(name: String) = RemoteEntry("s", name, true, 0, 0)

    @Test
    fun `folders come first and numbers go by value`() {
        val shown = Listing.shown(listOf(file("10"), file("9"), dir("z"), file(".nascosto")), "", Sorting())
        assertEquals(listOf("z", "9", "10"), shown.map { it.name })
    }

    @Test
    fun `descending order keeps folders first`() {
        val rows = listOf(file("a", 1), file("b", 2), dir("c"))
        assertEquals(listOf("c", "b", "a"), Listing.shown(rows, "", Sorting(SortBy.Size, isDescending = true)).map { it.name })
    }

    @Test
    fun `filter ignores case`() {
        assertEquals(listOf("Foto"), Listing.shown(listOf(file("Foto"), file("doc")), "FO", Sorting()).map { it.name })
    }

    @Test
    fun `shift selects a range and ctrl toggles one row`() {
        val rows = listOf("a", "b", "c", "d")
        assertEquals(setOf("b", "c", "d"), Listing.select(rows, setOf("d"), "d", "b", isCtrl = false, isShift = true))
        assertEquals(setOf("a"), Listing.select(rows, setOf("a", "b"), "a", "b", isCtrl = true, isShift = false))
        assertEquals(setOf("c"), Listing.select(rows, setOf("a", "b"), "a", "c", isCtrl = false, isShift = false))
    }

    @Test
    fun `sizes are written in Italian`() {
        assertEquals("512 byte", Listing.size(512))
        assertEquals("1,5 MB", Listing.size(1_572_864))
    }
}
