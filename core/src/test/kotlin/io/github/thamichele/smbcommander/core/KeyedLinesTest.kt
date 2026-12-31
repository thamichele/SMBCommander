package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KeyedLinesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file: File by lazy { File(folder.root, "facts.txt") }

    private fun open(maxLines: Int = 100) = KeyedLines(file, maxLines, encode = Float::toString, decode = String::toFloatOrNull)

    @Test
    fun valuesAreFoundAgainAtTheNextStart() {
        val first = open()
        assertTrue(first.put("a", 1.5f))
        assertTrue(first.put("b", 0.75f))
        assertFalse("a known key keeps its value", first.put("a", 9f))
        val second = open()
        assertEquals(1.5f, second["a"])
        assertEquals(0.75f, second["b"])
        assertNull(second["c"])
    }

    @Test
    fun aMissingFileIsEmpty() {
        assertNull(open()["a"])
        assertFalse(file.exists())
    }

    @Test
    fun aLineCutWhileBeingWrittenIsDroppedAndDoesNotSpoilTheNext() {
        file.writeText("a\t1.5\nb\t0.6")
        val lines = open()
        assertNull("0.6 may be the start of 0.66", lines["b"])
        lines.put("c", 2f)
        val again = open()
        assertEquals(1.5f, again["a"])
        assertEquals(2f, again["c"])
        assertNull(again["b"])
    }

    @Test
    fun linesItDoesNotUnderstandAreSkipped() {
        file.writeText("no separator\n\t3.0\nx\twords\na\t1.5\n")
        val lines = open()
        assertEquals(1.5f, lines["a"])
        assertNull(lines["x"])
        assertNull(lines[""])
    }

    @Test
    fun theFileDoesNotGrowForever() {
        val first = open(maxLines = 3)
        for (i in 1..5) first.put("k$i", i.toFloat())
        assertEquals("nothing is forgotten while the app runs", 1f, first["k1"])
        val second = open(maxLines = 3)
        assertNull(second["k2"])
        assertEquals(3f, second["k3"])
        assertEquals(listOf("k3\t3.0", "k4\t4.0", "k5\t5.0"), file.readLines())
    }

    @Test
    fun clearForgetsEverything() {
        val lines = open()
        lines.put("a", 1f)
        lines.clear()
        assertNull(lines["a"])
        assertNull(open()["a"])
        assertTrue("it can be learnt again", lines.put("a", 2f))
        assertEquals(2f, open()["a"])
    }
}
