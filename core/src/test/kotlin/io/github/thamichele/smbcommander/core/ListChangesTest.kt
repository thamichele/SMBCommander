package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListChangesTest {

    @Test
    fun theLastChoiceAboutALineCounts() {
        val changes = ListChanges()
        changes.add("a")
        changes.add("b")
        changes.remove("a")
        changes.remove("c")
        changes.add("c")
        assertEquals(ListChanges.Pending(setOf("b", "c"), setOf("a")), changes.pending())
        assertEquals(setOf("b", "c", "d"), changes.pending().applyTo(setOf("a", "d")))
    }

    @Test
    fun changesStayUntilTheyAreSaved() {
        val changes = ListChanges()
        changes.add("a")
        // a write that fails never calls saved: the change is still there
        assertEquals(setOf("a"), changes.pending().added)
        changes.saved(changes.pending())
        assertTrue(changes.pending().isEmpty)
    }

    @Test
    fun aChoiceMadeDuringAWriteStaysPending() {
        val changes = ListChanges()
        changes.add("a")
        changes.add("b")
        val writing = changes.pending()
        changes.remove("a")
        changes.saved(writing)
        assertEquals(ListChanges.Pending(emptySet(), setOf("a")), changes.pending())
    }
}
