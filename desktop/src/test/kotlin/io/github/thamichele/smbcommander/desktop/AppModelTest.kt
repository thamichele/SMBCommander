// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * AppModelTest.kt - tests of what the window shows after the sign-in, and of how files open
 */
package io.github.thamichele.smbcommander.desktop

import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.desktop.data.Folder
import io.github.thamichele.smbcommander.desktop.data.Keyring
import io.github.thamichele.smbcommander.desktop.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AppModelTest {
    @get:Rule
    val temp = TemporaryFolder()

    /* One thread, as the main one of the app. */
    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))

    @After
    fun tearDown() = scope.cancel()

    /* The files handed to the programs of the PC. */
    private val launched = CopyOnWriteArrayList<File>()

    private fun signIn(nas: MemoryNas): AppModel {
        val store = SettingsStore(File(temp.root, "config"))
        val model = AppModel(scope, store, Keyring("nessuno"), temp.newFolder(), openFs = { nas to "id" }, launchFile = { launched += it }, cacheDir = File(temp.root, "cache"))
        model.connect("nas", "michele", "segreto", "", remember = false)
        waitFor { model.isConnected && !model.isConnecting }
        return model
    }

    private fun waitFor(condition: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!condition()) delay(20) } }

    private fun nas(vararg folders: String) = MemoryNas(temp.newFolder("nas")).apply { folders.forEach { file(it, "").mkdirs() } }

    @Test
    fun `nothing of the NAS is shown or read until a folder is added`() {
        val nas = nas("Casa", "Admin")
        val model = signIn(nas)
        assertEquals(null, model.folder)
        assertEquals(emptyList<Folder>(), model.folders)
        assertEquals(emptyList<String>(), nas.listed)
    }

    @Test
    fun `an added folder opens, comes back after a restart and is the top`() {
        val nas = nas("Casa/Foto/2026")
        val model = signIn(nas)
        model.addFolder("Casa/Foto")
        waitFor { model.rows.isNotEmpty() }
        assertEquals(listOf("2026"), model.rows.map { it.name })
        model.up()
        assertEquals("Foto", model.path)
        assertEquals(Folder("Casa", "Foto"), signIn(nas).folder)
    }

    @Test
    fun `a forbidden folder is not added, and the sign-in is said to be good`() {
        val model = signIn(nas("Admin").apply { forbidden = setOf("Admin") })
        model.addFolder("Admin")
        waitFor { model.notice != null && "Admin" in model.notice!!.text }
        assertTrue("L'accesso al NAS è riuscito, ma l'utente «michele» non ha il permesso di aprire «Admin»" in model.notice!!.text)
        assertEquals(emptyList<Folder>(), model.folders)
    }

    @Test
    fun `a removed folder leaves the list and the screen`() {
        val model = signIn(nas("Casa"))
        model.addFolder("Casa")
        waitFor { model.folder != null }
        model.removeFolder(Folder("Casa", ""))
        waitFor { model.folders.isEmpty() }
        assertEquals(null, model.folder)
    }

    @Test
    fun `folders are read in every way they are typed`() {
        assertEquals(Folder("Backup$", "vecchi"), Folder.parse("""\\\\Backup$\\vecchi"""))
        assertEquals(Folder("Foto", ""), Folder.parse("smb://nas/Foto/"))
        assertEquals(null, Folder.parse(" / "))
    }

    private fun open(model: AppModel, name: String) = model.open(model.rows.first { it.name == name })

    private fun folderWith(vararg files: String): Pair<MemoryNas, AppModel> {
        val nas = nas("Casa")
        files.forEach { nas.file("Casa", it).apply { parentFile.mkdirs() }.writeText("prova") }
        val model = signIn(nas)
        model.addFolder("Casa")
        waitFor { model.rows.size == files.size }
        return nas to model
    }

    @Test
    fun `a photo opens in the app, with the other photos of the list in order`() {
        val (_, model) = folderWith("10.jpg", "9.jpg", "note.txt", "1.png")
        open(model, "9.jpg")
        assertEquals(listOf("1.png", "9.jpg", "10.jpg"), model.media.pages.map { it.name })
        assertEquals("9.jpg", model.media.viewed?.name)
        assertTrue(model.isCovered)
        model.media.turn(5)
        assertEquals("9.jpg", model.media.viewed?.name)
        model.discardViewed()
        assertEquals("10.jpg", model.media.viewed?.name)
        waitFor { model.rows.none { it.name == "9.jpg" } }
        model.media.closeViewer()
        assertEquals(emptyList<File>(), launched)
    }

    @Test
    fun `documents open outside, and so does a photo when asked`() {
        val (_, model) = folderWith("foto.jpg", "note.txt")
        open(model, "note.txt")
        waitFor { launched.size == 1 }
        model.openOutside(model.rows.first { it.name == "foto.jpg" })
        waitFor { launched.size == 2 }
        assertEquals(listOf("note.txt", "foto.jpg"), launched.map { it.name })
        assertEquals(null, model.media.viewed)
    }

    @Test
    fun `a zip opens as a folder, and its files open or are extracted next to it`() {
        val (nas, model) = folderWith("a.zip")
        ZipOutputStream(nas.file("Casa", "a.zip").outputStream()).use { zip ->
            for ((name, text) in listOf("dentro/b.txt" to "due", "c.txt" to "tre", "avvia.desktop" to "no")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
        open(model, "a.zip")
        waitFor { model.archive.items.size == 3 }
        assertEquals(listOf("dentro", "avvia.desktop", "c.txt"), model.archive.items.map { it.name })
        model.openFromArchive(model.archive.items[1])
        model.openFromArchive(model.archive.items[2])
        waitFor { launched.size == 1 }
        assertEquals("tre", launched.single().readText())
        model.extractFromArchive(null)
        waitFor { nas.file("Casa", "a/dentro/b.txt").exists() && !model.jobs.isRunning }
        assertEquals("due", nas.file("Casa", "a/dentro/b.txt").readText())
        assertEquals(0, nas.openFiles.get())
        model.archive.show("dentro")
        model.archive.up()
        model.archive.up()
        assertEquals(null, model.archive.entry)
    }

    @Test
    fun `cut files stay in the clipboard until the user says what to do with the names taken`() {
        val (nas, model) = folderWith("a.txt", "altra/a.txt")
        model.click(model.rows.first { it.name == "a.txt" }, isCtrl = false, isShift = false)
        model.copySelection(isMove = true)
        model.go("altra")
        waitFor { model.rows.any { it.path == "altra/a.txt" } }
        model.paste()
        waitFor { model.dialog is Dialog.Clash }
        val clash = model.dialog as Dialog.Clash
        model.dialog = null
        assertEquals(listOf("a.txt"), model.clip?.items?.map { it.name })
        clash.go(Conflict.KeepBoth)
        waitFor { !nas.file("Casa", "a.txt").exists() && !model.jobs.isRunning }
        assertEquals(null, model.clip)
    }

    @Test
    fun `the results of a search stay after one of them is discarded, and the folder is read again at the end`() {
        val (_, model) = folderWith("foto-a.txt", "foto-b.txt", "note.txt")
        model.search("foto")
        model.searchBelow()
        waitFor { model.found?.size == 2 && !model.isLoading }
        model.click(model.rows.first { it.name == "foto-a.txt" }, isCtrl = false, isShift = false)
        model.discardSelection()
        waitFor { model.rows.size == 1 }
        assertEquals(listOf("foto-b.txt"), model.found?.map { it.name })
        assertEquals(emptySet<String>(), model.selected)
        model.search("")
        waitFor { model.rows.map { it.name } == listOf("foto-b.txt", "note.txt") }
    }

    @Test
    fun `a connection is closed when what comes after the sign-in fails`() {
        val nas = nas("Casa")
        val blocked = temp.newFile("occupato")
        val model = AppModel(
            scope, SettingsStore(File(temp.root, "config")), Keyring("nessuno"), temp.newFolder(), openFs = { nas to "id" },
            cacheDir = blocked,
        )
        model.connect("nas", "michele", "segreto", "", remember = false)
        waitFor { model.connectError != null && !model.isConnecting }
        assertEquals(false, model.isConnected)
        assertEquals(1, nas.closings.get())
    }

    @Test
    fun `stopping every transfer waits until the one running has cleaned up`() = runBlocking {
        val jobs = Jobs(scope)
        val isRunning = CountDownLatch(1)
        val hasCleaned = AtomicBoolean()
        jobs.add("lento", onDone = {}) {
            isRunning.countDown()
            try {
                Thread.sleep(60_000)
            } finally {
                Thread.interrupted()
                Thread.sleep(200)
                hasCleaned.set(true)
            }
        }
        isRunning.await()
        jobs.stopAll()
        assertTrue(hasCleaned.get())
        assertEquals(emptyList<TransferJob>(), jobs.list.toList())
    }
}
