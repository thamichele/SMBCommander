/*
 * SmbNasFileSystem.kt - NasFileSystem over SMB 2/3, with the smbj library
 *
 * Keeps one authenticated session per NAS and reconnects on demand when the NAS fell asleep or the Wi-Fi changed: when
 * to reconnect and what to repeat is decided in SharedConnection.
 * Every message is signed and, with SMB 3, encrypted; the NAS must show the identity it was paired with before the
 * login is sent (see ServerIdentity). Routing between several NAS is MultiNasFileSystem's job, not this file's.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.hierynomus.smbj.share.Share
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * [NasFileSystem] over SMB 2/3 with smbj. Keeps one authenticated session and reconnects on demand.
 * [onPaired] receives the NAS identity the first time a server without one connects, so it can be stored.
 */
class SmbNasFileSystem(
    private val server: NasServer,
    private val onPaired: (String) -> Unit = {},
) : NasFileSystem {

    private val client = SMBClient(
        SmbConfig.builder()
            .withTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .withSoTimeout(SOCKET_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // Android ships a stripped BouncyCastle: use the full one bundled with the app
            .withSecurityProvider(BCSecurityProvider())
            .withDfsEnabled(false)
            // every message is signed, so nobody on the network can alter files on their way; with SMB 3 the
            // traffic is also encrypted. NAS without SMB 3 encryption still work, signed but readable
            .withSigningRequired(true)
            .withEncryptData(true)
            .build()
    )
    private val shared = SharedConnection(
        open = ::openLink,
        isAlive = { it.connection.isConnected },
        release = { it.close() },
        isLost = ::isLost,
    )
    private val sharesLock = Any()

    /** Identity of the NAS this connects to: the paired one, or the one seen at the first connection. */
    @Volatile
    var serverId: String = server.serverId
        private set

    /**
     * connect() - connects and authenticates now instead of at the first file operation
     *
     * Context: blocking.
     * Return: nothing; wrong credentials or an unknown NAS surface right away as [NasException].
     */
    fun connect() {
        shared.get()
    }

    override fun listShares(): List<String> = shared.use { link, _ ->
        // the RPC library never closes its pipe: closing IPC$ does it. One caller at a time, since they share IPC$
        synchronized(sharesLock) {
            link.session.connectShare(IPC_SHARE).use {
                ServerService(SMBTransportFactories.SRVSVC.getTransport(link.session)).shares1
                    // low bits 0 = disk share; the "special" bit marks administrative shares such as ADMIN$ and C$
                    .filter { (it.type and STYPE_MASK) == STYPE_DISKTREE && (it.type and STYPE_SPECIAL) == 0 }
                    .map { it.netName }
                    .sortedWith(NaturalOrder)
            }
        }
    }

    override fun list(share: String, path: String): List<RemoteEntry> = onDisk(share) { disk, _ ->
        val dir = RemotePath.normalize(path)
        disk.list(RemotePath.toSmb(dir))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map {
                RemoteEntry(
                    share = share,
                    path = RemotePath.child(dir, it.fileName),
                    isDirectory = EnumWithValue.EnumUtils.isSet(
                        it.fileAttributes,
                        FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                    ),
                    size = it.endOfFile,
                    modified = it.lastWriteTime.toEpochMillis(),
                )
            }
    }

    override fun stat(share: String, path: String): RemoteEntry? = onDisk(share) { disk, _ ->
        try {
            val info = disk.getFileInformation(RemotePath.toSmb(path))
            RemoteEntry(
                share = share,
                path = RemotePath.normalize(path),
                isDirectory = info.standardInformation.isDirectory,
                size = info.standardInformation.endOfFile,
                modified = info.basicInformation.lastWriteTime.toEpochMillis(),
            )
        } catch (e: SMBApiException) {
            if (e.status in NOT_FOUND) null else throw e
        }
    }

    override fun openRead(share: String, path: String): InputStream =
        onDisk(share) { disk, _ -> streamOf(openForRead(disk, path)) }

    override fun download(share: String, path: String, out: OutputStream, progress: Progress) {
        // the size comes from the open file: no separate stat() round trip before the bytes start
        val file = onDisk(share) { disk, _ -> openForRead(disk, path) }
        streamOf(file).use { input ->
            val total = try {
                file.fileInformation.standardInformation.endOfFile
            } catch (e: SMBApiException) {
                // only the progress bar needs it
                UNKNOWN_SIZE
            }
            copy(input, out, total, progress)
        }
    }

    override fun upload(share: String, path: String, input: InputStream, length: Long, progress: Progress) {
        onDisk(share) { disk, _ -> openForWrite(disk, path, EnumSet.of(AccessMask.GENERIC_WRITE)) }.use { file ->
            file.outputStream.use { out -> copy(input, out, length, progress) }
        }
    }

    override fun createDirectory(share: String, path: String) = onDisk(share) { disk, again ->
        val smbPath = RemotePath.toSmb(path)
        try {
            disk.mkdir(smbPath)
        } catch (e: SMBApiException) {
            // on the second run an empty folder with this name is the one the first run made before the drop
            val madeBefore = again && e.status == NtStatus.STATUS_OBJECT_NAME_COLLISION && isEmptyFolder(disk, smbPath)
            if (!madeBefore) throw e
        }
    }

    override fun delete(share: String, path: String) {
        val smbPath = RemotePath.toSmb(path)
        var found = false
        onDisk(share) { disk, _ ->
            val info = try {
                disk.getFileInformation(smbPath).standardInformation
            } catch (e: SMBApiException) {
                // seen before the connection dropped and gone now: the first run deleted it
                if (found && e.status in DELETED) return@onDisk
                throw e
            }
            found = true
            if (info.isDirectory) disk.rmdir(smbPath, true) else disk.rm(smbPath)
        }
    }

    override fun deleteIfEmpty(share: String, path: String): Boolean = onDisk(share) { disk, _ ->
        try {
            disk.rmdir(RemotePath.toSmb(path), false)
            true
        } catch (e: SMBApiException) {
            if (e.status != NtStatus.STATUS_DIRECTORY_NOT_EMPTY) throw e
            false
        }
    }

    override fun space(share: String): DiskSpace? = onDisk(share) { disk, _ ->
        val info = disk.shareInformation
        if (info.totalSpace > 0) DiskSpace(info.totalSpace, info.callerFreeSpace) else null
    }

    override fun rename(share: String, from: String, to: String, replace: Boolean) {
        val target = RemotePath.toSmb(to)
        var found = false
        onDisk(share) { disk, again ->
            try {
                disk.open(
                    RemotePath.toSmb(from),
                    EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null
                ).use {
                    found = true
                    it.rename(target, replace)
                }
            } catch (e: SMBApiException) {
                // opened before the connection dropped, gone now and present at the target: the first run renamed it
                val renamedBefore = again && found && e.status in NOT_FOUND && exists(disk, target)
                if (!renamedBefore) throw e
            }
        }
    }

    override fun openRandom(share: String, path: String): RandomReader = onDisk(share) { disk, _ ->
        val file = openForRead(disk, path)
        val length = try {
            file.fileInformation.standardInformation.endOfFile
        } catch (e: Exception) {
            file.closeSilently()
            throw e
        }
        object : RandomReader {
            override val size: Long = length

            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= size) return -1
                return file.read(buffer, position, offset, length).let { if (it <= 0) -1 else it }
            }

            override fun close() = file.close()
        }
    }

    override fun copyFile(fromShare: String, from: String, toShare: String, to: String, progress: Progress): String? {
        val total = stat(fromShare, from)?.size ?: UNKNOWN_SIZE
        progress(0, total)
        // server-side copy (FSCTL_SRV_COPYCHUNK): the NAS copies the bytes itself
        val copiedOnNas = try {
            shared.use { link, _ ->
                openForRead(link.disk(fromShare), from).use { source ->
                    openForWrite(link.disk(toShare), to, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE))
                        .use { target -> source.remoteCopyTo(target) }
                }
            }
            true
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            // refused, or not possible between these shares: the copy below works, or says what is wrong
            false
        }
        if (copiedOnNas) {
            progress(total, total)
            return null
        }
        return Integrity.HashingInputStream(openRead(fromShare, from)).use { input ->
            upload(toShare, to, input, total, progress)
            input.sha256()
        }
    }

    override fun close() {
        shared.close()
        client.close()
    }

    /* Runs [block] on one share; its second argument is the one of SharedConnection.use. */
    private fun <T> onDisk(share: String, block: (disk: DiskShare, again: Boolean) -> T): T =
        shared.use { link, again -> block(link.disk(share), again) }

    /* Connects, checks the identity of the NAS and logs in; on any error nothing stays open. */
    private fun openLink(): Link {
        var connection: Connection? = null
        try {
            connection = client.connect(server.host)
            val presented = connection.connectionContext.serverGuid?.takeIf { it != NO_GUID }?.toString()
            // checked before authenticating: an impostor never sees the login
            if (!ServerIdentity.accepts(serverId, presented)) throw NasException(MSG_OTHER_NAS)
            val login = AuthenticationContext(server.username, server.password.toCharArray(), server.domain)
            val session = connection.authenticate(login)
            if (serverId.isEmpty() && presented != null) {
                serverId = presented
                onPaired(presented)
            }
            return Link(connection, session)
        } catch (e: Exception) {
            connection?.closeNow()
            throw connectError(e)
        }
    }

    /* An error met while connecting, with a message for the user where there is one. */
    private fun connectError(e: Exception): Exception = when {
        // the caller was cancelled: nothing is wrong with the NAS
        isInterruption(e) -> InterruptedException()
        // the NAS let us in as guest (unknown user): a guest session cannot be signed, so it is refused
        e is SMB2GuestSigningRequiredException -> NasException(MSG_GUEST, e)
        e is SMBApiException && e.status == NtStatus.STATUS_LOGON_FAILURE -> NasException(MSG_LOGON_FAILURE, e)
        e is SMBApiException -> NasException("Accesso negato: ${e.status}", e)
        e is IOException -> NasException("NAS non raggiungibile: ${e.message ?: e.javaClass.simpleName}", e)
        else -> e
    }

    /* One authenticated connection and the shares opened on it: they live and die together. */
    private class Link(val connection: Connection, val session: Session) {
        private val disks = HashMap<String, DiskShare>()

        fun disk(share: String): DiskShare = synchronized(disks) {
            disks[share]?.takeIf { it.isConnected } ?: openDisk(share).also { disks[share] = it }
        }

        fun close() = connection.closeNow()

        private fun openDisk(share: String): DiskShare {
            val opened: Share = session.connectShare(share)
            return opened as? DiskShare ?: throw NasException("\"$share\" non è una cartella condivisa")
        }
    }

    /* Opens an existing file for reading; the caller runs it inside onDisk and closes it. */
    private fun openForRead(disk: DiskShare, path: String): File = disk.openFile(
        RemotePath.toSmb(path),
        EnumSet.of(AccessMask.GENERIC_READ),
        null,
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN,
        null
    )

    /* Opens [path] with [access], creating it or emptying it first; the caller runs it inside onDisk. */
    private fun openForWrite(disk: DiskShare, path: String, access: Set<AccessMask>): File = disk.openFile(
        RemotePath.toSmb(path),
        access,
        null,
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OVERWRITE_IF,
        null
    )

    /* The bytes of [file] as a stream whose close() also closes the file on the NAS. */
    private fun streamOf(file: File): InputStream = object : FilterInputStream(file.inputStream) {
        override fun close() {
            try {
                super.close()
            } finally {
                file.close()
            }
        }
    }

    private fun exists(disk: DiskShare, smbPath: String): Boolean = try {
        disk.getFileInformation(smbPath)
        true
    } catch (e: SMBApiException) {
        if (e.status in NOT_FOUND) false else throw e
    }

    private fun isEmptyFolder(disk: DiskShare, smbPath: String): Boolean =
        disk.getFileInformation(smbPath).standardInformation.isDirectory &&
            disk.list(smbPath).all { it.fileName == "." || it.fileName == ".." }

    private fun copy(input: InputStream, out: OutputStream, total: Long, progress: Progress) {
        val buffer = ByteArray(BUFFER_SIZE)
        var done = 0L
        progress(0, total)
        try {
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                done += read
                progress(done, total)
            }
            out.flush()
        } catch (e: Exception) {
            // cancelled during a read or a write: not an error of the connection
            throw if (isInterruption(e)) InterruptedException() else e
        }
    }

    private companion object {
        /*
         * True when the connection is gone. An answer of the NAS or a NasException is not, except for the statuses
         * that say the NAS closed the session itself: it stays connected, but every later call would fail.
         */
        fun isLost(e: Exception): Boolean = when (e) {
            is NasException, is InterruptedException -> false
            is SMBApiException -> e.status in SESSION_GONE
            else -> true
        }

        /*
         * Closes without saying goodbye: a connection that dropped would wait for answers that never come, and the
         * NAS ends the session by itself when the connection closes. An error here changes nothing: it is discarded.
         */
        fun Connection.closeNow() {
            runCatching { close(true) }
        }

        const val IPC_SHARE = "IPC$"
        const val BUFFER_SIZE = 1 shl 20
        const val TIMEOUT_SECONDS = 20L
        const val SOCKET_TIMEOUT_SECONDS = 60L

        /* Share types of MS-SRVS 2.2.2.4: the low bits say disk, printer, device or IPC; one high bit says special. */
        const val STYPE_MASK = 0xFFFF
        const val STYPE_DISKTREE = 0
        const val STYPE_SPECIAL = 0x80000000.toInt()

        const val MSG_OTHER_NAS = "A questo indirizzo risponde un NAS diverso da quello collegato. Se hai cambiato o " +
            "rinominato il NAS, collegalo di nuovo dalle impostazioni."
        const val MSG_GUEST = "Il NAS non riconosce l'utente: controlla utente e password"
        const val MSG_LOGON_FAILURE = "Utente o password non corretti"
        val NO_GUID = UUID(0, 0)
        val NOT_FOUND = setOf(
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
            NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
            NtStatus.STATUS_NO_SUCH_FILE,
        )
        val DELETED = NOT_FOUND + NtStatus.STATUS_DELETE_PENDING
        val SESSION_GONE = setOf(
            NtStatus.STATUS_USER_SESSION_DELETED,
            NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
            NtStatus.STATUS_NETWORK_NAME_DELETED,
        )
    }
}
