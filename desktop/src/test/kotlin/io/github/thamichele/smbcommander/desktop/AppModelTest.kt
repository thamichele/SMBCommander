// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * AppModelTest.kt - tests of what the window shows right after the sign-in
 */
package io.github.thamichele.smbcommander.desktop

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

class AppModelTest {
    @get:Rule
    val temp = TemporaryFolder()

    /* One thread, as the main one of the app. */
    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))

    @After
    fun tearDown() = scope.cancel()

    private fun signIn(nas: MemoryNas): AppModel {
        val store = SettingsStore(File(temp.root, "config"))
        val model = AppModel(scope, store, Keyring("nessuno"), temp.newFolder(), openFs = { nas to "id" }, cacheDir = File(temp.root, "cache"))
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
}
