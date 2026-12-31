package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class SharedConnectionTest {

    private class Link {
        var alive = true
    }

    private val opened = mutableListOf<Link>()
    private val shared = SharedConnection(
        open = { Link().also { opened += it } },
        isAlive = { it.alive },
        release = { it.alive = false },
        isLost = { it is IOException },
    )

    @Test
    fun aDroppedConnectionIsReopenedOnce() {
        val runs = mutableListOf<Boolean>()
        val result = shared.use { _, again ->
            runs += again
            if (!again) throw IOException("asleep")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(listOf(false, true), runs)
        assertEquals(listOf(false, true), opened.map { it.alive })
    }

    @Test
    fun aSecondDropIsAnErrorForTheUser() {
        try {
            shared.use { _, _ -> throw IOException("no route") }
            fail("both runs lost the connection")
        } catch (e: NasException) {
            assertEquals("Connessione al NAS interrotta: no route", e.message)
        }
        assertEquals(2, opened.size)
    }

    @Test
    fun aLateErrorDoesNotCloseTheConnectionOpenedSince() {
        shared.use { old, again ->
            if (!again) {
                // meanwhile another thread meets the same drop and reconnects
                old.alive = false
                shared.get()
                throw IOException("late")
            }
        }
        assertEquals(2, opened.size)
        assertTrue(opened.last().alive)
    }

    @Test
    fun aCancelledThreadLeavesTheConnectionOpen() {
        var runs = 0
        try {
            // as smbj reports it: wrapped, and with the mark on the thread already cleared
            shared.use { _, _ -> runs++; throw IOException(IllegalStateException(InterruptedException())) }
            fail("the thread was interrupted")
        } catch (_: InterruptedException) {
        }
        assertEquals("a cancelled operation is not repeated", 1, runs)
        assertSame(opened.single(), shared.get())
        assertTrue(opened.single().alive)
    }

    @Test
    fun aThreadAlreadyCancelledCanStillCleanUp() {
        Thread.currentThread().interrupt()
        val marked = shared.use { _, _ -> Thread.currentThread().isInterrupted }
        assertFalse("the clean-up must not fail at its first wait", marked)
        assertTrue("the caller still knows it was cancelled", Thread.interrupted())
    }

    @Test
    fun anAnswerOfTheNasIsNotRepeated() {
        var runs = 0
        try {
            shared.use { _, _ -> runs++; throw IllegalStateException("denied") }
            fail("the error must reach the caller")
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, runs)
        assertTrue(opened.single().alive)
    }

    @Test
    fun aClosedConnectionIsNeverReopened() {
        val link = shared.get()
        shared.close()
        assertFalse(link.alive)
        try {
            shared.get()
            fail("closed for good")
        } catch (e: NasException) {
            // what makes a queued transfer try again
            assertTrue(e.cause is IOException)
        }
        assertEquals(1, opened.size)
    }
}
