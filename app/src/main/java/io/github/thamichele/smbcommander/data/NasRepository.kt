/*
 * NasRepository.kt - the SMB connections of the app: the main NAS and the other NAS
 *
 * Opens, keeps and closes the connections and gives every screen one file system for all of them. Storing the
 * settings is CredentialStore's job.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.data

import io.github.thamichele.smbcommander.core.MultiNasFileSystem
import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.NasServer
import io.github.thamichele.smbcommander.core.NasShares
import io.github.thamichele.smbcommander.core.SmbNasFileSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the SMB connections of the app: the main NAS and the other NAS the user added. Every screen gets one file
 * system for all of them ([fs]): the share name tells which NAS a call goes to, see NasShares.
 */
class NasRepository(private val credentials: CredentialStore) {

    /* The connection to the main NAS; replaced only under [mainLock], together with the saved settings. */
    @Volatile
    private var current: NasFileSystem? = null
    private val mainLock = Any()

    /* Connections to the other NAS by id, opened on first use. */
    private val otherConnections = HashMap<String, NasFileSystem>()

    /* Closes the connections no longer used: closing may wait for one still being opened. */
    private val closing = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val router = MultiNasFileSystem(main = ::mainFs, other = ::otherFs)

    init {
        NasShares.names = credentials.otherNames()
    }

    val isConfigured: Boolean get() = current != null || credentials.hasServer()

    /**
     * server() - the settings of the main NAS
     *
     * Context: blocking: decrypts the password.
     * Return: them, or null when none are saved.
     */
    fun server(): NasServer? = credentials.load()

    /**
     * host() - the address of the main NAS, for screens that only show it
     *
     * Return: the address, or null.
     */
    fun host(): String? = credentials.host()

    /**
     * user() - the user of the main NAS, for screens that only show it
     *
     * Return: the user, "" when none.
     */
    fun user(): String = credentials.user()

    /**
     * connect() - checks the settings by really connecting, then keeps them
     * @param server the settings typed by the user
     *
     * Pairs again with whichever NAS answers now.
     *
     * Context: suspends on Dispatchers.IO.
     * Return: nothing; a failure is thrown as NasException.
     */
    suspend fun connect(server: NasServer) = withContext(Dispatchers.IO) {
        val fs = connected(server.copy(serverId = ""))
        synchronized(mainLock) {
            credentials.save(server.copy(serverId = fs.serverId))
            replaceMain(fs)
        }
    }

    /**
     * follow() - follows the paired NAS to a new address the router gave it
     * @param address where it may answer now
     *
     * Its identity is checked before any login, so a different machine there never receives the password.
     *
     * Context: suspends on Dispatchers.IO.
     * Return: true when it was the paired NAS and the new address is saved.
     */
    suspend fun follow(address: String): Boolean = withContext(Dispatchers.IO) {
        val saved = credentials.load() ?: return@withContext false
        if (saved.serverId.isEmpty() || saved.host.equals(address, ignoreCase = true)) return@withContext false
        val fs = try {
            connected(saved.copy(host = address))
        } catch (_: Exception) {
            // nobody there, or another machine: the caller tries the next address
            return@withContext false
        }
        synchronized(mainLock) {
            // the user may have forgotten or changed the NAS while this was connecting: their choice wins
            val unchanged = credentials.load() == saved
            if (unchanged) {
                credentials.save(saved.copy(host = address))
                replaceMain(fs)
            } else {
                closeLater(fs)
            }
            unchanged
        }
    }

    /**
     * forget() - closes every connection and forgets every NAS
     *
     * Context: does not wait for the connections to close.
     * Return: nothing.
     */
    fun forget() {
        // the settings go first: nothing can open a new connection from them once the old one is taken away
        credentials.clear()
        synchronized(mainLock) { replaceMain(null) }
        synchronized(otherConnections) {
            otherConnections.values.forEach(::closeLater)
            otherConnections.clear()
        }
        NasShares.names = emptyMap()
    }

    /**
     * otherNas() - the other NAS
     *
     * Return: them, in the order they were added.
     */
    fun otherNas(): List<OtherNas> = credentials.otherNas()

    /**
     * hostOf() - the address of the NAS that holds a share, for screens that only show it
     * @param share any share name of the app
     *
     * Return: the address, or null when unknown.
     */
    fun hostOf(share: String): String? {
        val id = NasShares.nasOf(share) ?: return host()
        return credentials.otherHost(id)
    }

    /**
     * saveOther() - checks another NAS by really connecting to it, then keeps it
     * @param id the NAS to change, or null to add a new one
     * @param name the name shown for its folder
     * @param server address and credentials; an empty password keeps the saved one when address and user are the same
     *
     * Like the main NAS it is paired with whichever machine answers now, and later refused if another one answers.
     *
     * Context: suspends on the IO dispatcher.
     * Return: the saved NAS.
     */
    suspend fun saveOther(id: String?, name: String, server: NasServer): OtherNas = withContext(Dispatchers.IO) {
        val old = id?.let(credentials::otherNas)
        val keepPassword = old != null && server.password.isEmpty() &&
            old.server.host == server.host && old.server.username == server.username
        val full = if (keepPassword) server.copy(password = old.server.password) else server
        val fs = connected(full.copy(serverId = ""))
        val nas = OtherNas(id ?: credentials.newOtherId(), name, full.copy(serverId = fs.serverId))
        synchronized(otherConnections) {
            credentials.saveOther(nas)
            otherConnections.put(nas.id, fs)?.let(::closeLater)
        }
        NasShares.names = credentials.otherNames()
        nas
    }

    /**
     * removeOther() - closes and forgets another NAS
     * @param id the NAS
     *
     * Context: does not wait for the connection to close.
     * Return: nothing.
     */
    fun removeOther(id: String) {
        synchronized(otherConnections) {
            credentials.removeOther(id)
            otherConnections.remove(id)?.let(::closeLater)
        }
        NasShares.names = credentials.otherNames()
    }

    /**
     * fs() - one file system for every NAS: the share name chooses the NAS, see NasShares
     *
     * Return: the shared file system; never close it.
     */
    fun fs(): NasFileSystem = router

    private fun otherFs(id: String): NasFileSystem? = synchronized(otherConnections) {
        otherConnections[id] ?: credentials.otherNas(id)?.let { nas ->
            SmbNasFileSystem(nas.server, onPaired = { credentials.saveOtherPairing(id, it) })
                .also { otherConnections[id] = it }
        }
    }

    /** The file system of the main NAS, created from the saved settings on first use. */
    private fun mainFs(): NasFileSystem = current ?: synchronized(mainLock) {
        current ?: SmbNasFileSystem(
            credentials.load() ?: throw NasException("NAS non configurato"),
            onPaired = credentials::savePairing,
        ).also { current = it }
    }

    /* A file system for [server] that has already connected; on failure nothing stays open. Blocking. */
    private fun connected(server: NasServer): SmbNasFileSystem {
        val fs = SmbNasFileSystem(server)
        try {
            fs.connect()
        } catch (e: Exception) {
            fs.close()
            throw e
        }
        return fs
    }

    /* Puts [fs] in place of the connection to the main NAS; the caller holds [mainLock]. */
    private fun replaceMain(fs: NasFileSystem?) {
        current?.let(::closeLater)
        current = fs
    }

    private fun closeLater(fs: NasFileSystem) {
        closing.launch { fs.close() }
    }

    /**
     * io() - runs NAS work off the main thread
     * @param block the work, given the file system
     *
     * Context: suspends on Dispatchers.IO.
     * Return: what [block] returned.
     */
    suspend fun <T> io(block: (NasFileSystem) -> T): T = withContext(Dispatchers.IO) { block(fs()) }
}
