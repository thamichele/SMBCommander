// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * DataTest.kt - tests of what the app does with files of the PC: transfers, open files, settings, keyring
 */
package io.github.thamichele.smbcommander.desktop

import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.core.TransferLog
import io.github.thamichele.smbcommander.core.Transfers
import io.github.thamichele.smbcommander.desktop.data.EditSessions
import io.github.thamichele.smbcommander.desktop.data.Folder
import io.github.thamichele.smbcommander.desktop.data.Keyring
import io.github.thamichele.smbcommander.desktop.data.LocalTransfers
import io.github.thamichele.smbcommander.desktop.data.Settings
import io.github.thamichele.smbcommander.desktop.data.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class DataTest {
    @get:Rule
    val temp = TemporaryFolder()
    private lateinit var nas: MemoryNas
    private lateinit var pc: File
    private lateinit var transfers: LocalTransfers

    /* Later than the moment a saved file is considered complete. */
    private val later get() = System.currentTimeMillis() + 10_000

    @Before
    fun setUp() {
        nas = MemoryNas(temp.newFolder("nas"))
        nas.file("casa", "").mkdirs()
        pc = temp.newFolder("pc")
        transfers = LocalTransfers(nas, Transfers.Listener { _, _, _ -> })
    }

    @Test
    fun `a folder goes up and comes back the same`() {
        File(pc, "viaggio/2026").mkdirs()
        File(pc, "viaggio/2026/nota.txt").writeText("ciao")
        transfers.upload(listOf(File(pc, "viaggio")), "casa", "", Conflict.KeepBoth, TransferLog())
        assertEquals("ciao", nas.file("casa", "viaggio/2026/nota.txt").readText())
        transfers.download(listOf(nas.stat("casa", "viaggio")!!), pc, TransferLog())
        assertEquals("ciao", File(pc, "viaggio (2)/2026/nota.txt").readText())
    }

    @Test
    fun `names the NAS forbids and links are reported, the rest goes up`() {
        val dir = File(pc, "misto").apply { mkdirs() }
        File(dir, "ora 12:30").writeText("x")
        File(dir, "buono").writeText("y")
        Files.createSymbolicLink(File(dir, "giro").toPath(), dir.toPath())
        val leftOut = transfers.upload(listOf(dir), "casa", "", Conflict.KeepBoth, TransferLog())
        assertEquals(setOf("ora 12:30", "giro"), leftOut.map { it.name }.toSet())
        assertEquals(listOf("buono"), nas.file("casa", "misto").list()!!.toList())
    }

    @Test
    fun `skip leaves the file of the NAS and keep both gives a number`() {
        nas.file("casa", "a.txt").writeText("vecchio")
        val local = File(pc, "a.txt").apply { writeText("nuovo") }
        transfers.upload(listOf(local), "casa", "", Conflict.Skip, TransferLog())
        assertEquals("vecchio", nas.file("casa", "a.txt").readText())
        transfers.upload(listOf(local), "casa", "", Conflict.KeepBoth, TransferLog())
        assertEquals("nuovo", nas.file("casa", "a (2).txt").readText())
    }

    private fun openForEditing(sessions: EditSessions): File {
        nas.file("casa", "doc.txt").writeText("uno")
        val entry = nas.stat("casa", "doc.txt")!!
        return sessions.open(entry) { transfers.downloadFile(entry, it) }
    }

    @Test
    fun `a changed file goes back to the NAS, also after a restart`() {
        val root = temp.newFolder("edit")
        openForEditing(EditSessions(root, "id")).writeText("due")
        assertTrue(EditSessions(root, "altro").sync(nas, later).sent.isEmpty())
        assertEquals(listOf("doc.txt"), EditSessions(root, "id").sync(nas, later).sent)
        assertEquals("due", nas.file("casa", "doc.txt").readText())
        assertTrue(EditSessions(root, "id").sync(nas, later).sent.isEmpty())
    }

    @Test
    fun `a file changed on both sides is kept twice`() {
        val sessions = EditSessions(temp.newFolder("edit"), "id")
        openForEditing(sessions).writeText("mio")
        nas.file("casa", "doc.txt").writeText("di un altro")
        assertEquals(1, sessions.sync(nas, later).notes.size)
        assertEquals("di un altro", nas.file("casa", "doc.txt").readText())
        assertEquals("mio", nas.file("casa", "doc (modificato).txt").readText())
    }

    @Test
    fun `a change that did not arrive is tried again`() {
        val sessions = EditSessions(temp.newFolder("edit"), "id")
        openForEditing(sessions).writeText("due")
        nas.isOffline = true
        assertEquals(1, sessions.sync(nas, later).notes.size)
        nas.isOffline = false
        assertEquals(listOf("doc.txt"), sessions.sync(nas, later).sent)
        assertEquals("due", nas.file("casa", "doc.txt").readText())
    }

    @Test
    fun `settings come back and only the user can read them`() {
        val dir = File(temp.root, "config")
        val settings = Settings("nas.local", "michele", "", "guid", listOf(Folder("Nascosta$", ""), Folder("Casa", "Foto/2026")), isDark = true)
        SettingsStore(dir).save(settings)
        assertEquals(settings, SettingsStore(dir).load())
        val mode = Files.getPosixFilePermissions(File(dir, "settings.properties").toPath())
        assertEquals("rw-------", PosixFilePermissions.toString(mode))
    }

    @Test
    fun `without a keyring nothing is stored`() {
        val keyring = Keyring("comando-che-non-esiste")
        assertFalse(keyring.save("nas", "io", "segreto"))
        assertNull(keyring.load("nas", "io"))
    }

    @Test
    fun `the password reaches the keyring on standard input only`() {
        val log = File(temp.root, "log")
        val tool = File(temp.root, "tool").apply {
            writeText("#!/bin/sh\necho \"\$@\" > '$log'\n[ \"\$1\" = store ] && cat > '$log.in'\necho -n segreto\n")
            setExecutable(true)
        }
        assertTrue(Keyring(tool.path).save("nas", "io", "segreto"))
        assertFalse("segreto" in log.readText())
        assertEquals("segreto", File("$log.in").readText())
        assertEquals("segreto", Keyring(tool.path).load("nas", "io"))
    }
}
