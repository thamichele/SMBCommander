/*
 * EditSync.kt - opening a NAS file in another app and bringing the changes back safely
 *
 * Decides whether a file edited on the phone can simply be uploaded, or changed on the NAS meanwhile, or vanished
 * from it. Holds the safe upload every feature uses (temporary name, read back, SHA-256 check, one rename) and the
 * choice of free names ("name (2).ext"). Downloading the file and asking the user are the app's job.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import java.io.File
import java.io.InputStream
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A NAS file opened for editing: downloaded to [localFile] and handed to another app.
 * [baseHash], [remoteSize] and [remoteModified] describe the version both sides last agreed on.
 */
data class EditSession(
    val id: String,
    val share: String,
    val path: String,
    val localFile: File,
    val baseHash: String,
    val remoteSize: Long,
    val remoteModified: Long,
    val openedAt: Long,
)

sealed interface SyncDecision {
    /** The local copy did not change: nothing to upload. */
    data object Unchanged : SyncDecision

    /** Changed locally, untouched on the NAS: safe to overwrite. */
    data object Upload : SyncDecision

    /** Changed on both sides: the user decides. */
    data class Conflict(val remote: RemoteEntry) : SyncDecision

    /** Changed locally but the file is gone from the NAS (deleted or renamed meanwhile). */
    data object RemoteMissing : SyncDecision
}

/** The rules that bring an edited file back to the NAS without losing anybody's changes. */
object EditSync {

    /* A failed check of an upload is tried once more before it is reported. */
    private const val UPLOAD_ATTEMPTS = 2

    /* The first number a taken name gets: "name (2).ext". */
    private const val FIRST_FREE_NUMBER = 2

    /* New names tried when each one is taken by somebody else before the file gets it. */
    private const val NAME_ATTEMPTS = 5

    /* Temporary files being written now, as "share/path": two uploads of the same file take turns. */
    private val tempFilesInUse = HashSet<String>()
    private val tempLock = ReentrantLock()
    private val tempFreed = tempLock.newCondition()

    /**
     * decide() - what to do with a file edited on the phone
     * @param session the file as it was when it was opened
     * @param localHash SHA-256 of the local copy now
     * @param remote the file on the NAS now, or null when it is gone
     *
     * Return: the decision; only [SyncDecision.Upload] can be carried out without asking the user.
     */
    fun decide(session: EditSession, localHash: String, remote: RemoteEntry?): SyncDecision = when {
        localHash == session.baseHash -> SyncDecision.Unchanged
        remote == null -> SyncDecision.RemoteMissing
        remote.size != session.remoteSize || remote.modified != session.remoteModified -> SyncDecision.Conflict(remote)
        else -> SyncDecision.Upload
    }

    /**
     * safeOverwrite() - uploads a local file over [path] without ever leaving a half-written file there
     * @param fs the file system
     * @param share the share
     * @param path the file to write
     * @param local the bytes to send
     * @param progress bytes sent so far and the total
     *
     * The data goes to a hidden temporary file in the same folder, which then replaces the target in one rename.
     *
     * Context: blocking.
     * Return: the target as the NAS now reports it.
     */
    fun safeOverwrite(fs: NasFileSystem, share: String, path: String, local: File, progress: Progress = { _, _ -> }): RemoteEntry =
        safeUpload(fs, share, path, local.length(), { local.inputStream() }, progress = progress)

    /**
     * safeUpload() - like [safeOverwrite], for content that is not a local file (a document picked from another app)
     * @param fs the file system
     * @param share the share
     * @param path the file to write
     * @param length bytes expected, or [UNKNOWN_SIZE]
     * @param open opens the content; called again for the second attempt
     * @param replace false when [path] was chosen because it was free: a file that took the name in the meantime is
     * then left alone, and this one gets a numbered name
     * @param progress bytes sent so far and the total
     *
     * Before the rename the temporary file is read back from the NAS: only when its SHA-256 equals the hash of the
     * bytes sent does it replace the target. A mismatch is retried once, then reported; the target is never touched.
     *
     * Context: blocking.
     * Return: the target as the NAS now reports it.
     */
    fun safeUpload(
        fs: NasFileSystem,
        share: String,
        path: String,
        length: Long,
        open: () -> InputStream,
        replace: Boolean = true,
        progress: Progress = { _, _ -> },
    ): RemoteEntry {
        val name = RemotePath.name(path)
        val written = withTempFile(fs, share, path) { temp ->
            repeat(UPLOAD_ATTEMPTS) {
                val sent = open().use { input -> Integrity.HashingInputStream(input).also { fs.upload(share, temp, it, length, progress) } }
                if (length >= 0 && sent.bytes != length) {
                    throw Integrity.mismatch(name, "letti ${sent.bytes} byte invece di $length: il file è cambiato durante il caricamento")
                }
                val hash = sent.sha256()
                if (Integrity.remoteSha256(fs, share, temp) == hash) return@withTempFile takeName(fs, share, temp, path, hash, replace)
            }
            throw Integrity.mismatch(name, "il contenuto arrivato sul NAS è diverso")
        }
        return fs.stat(share, written) ?: throw NasException("Il file caricato non risulta sul NAS")
    }

    /*
     * Runs [block] with the hidden temporary name next to [path], for one caller at a time: two uploads of the same
     * file would write into each other's copy. When [block] fails the temporary file is deleted, also when it failed
     * because the thread was interrupted (pause, cancel): the NAS library refuses to work on an interrupted thread,
     * so the interruption is put aside for that one call.
     */
    internal fun <T> withTempFile(fs: NasFileSystem, share: String, path: String, block: (temp: String) -> T): T {
        val temp = RemotePath.child(RemotePath.parent(path), RemotePath.uploadTempName(RemotePath.name(path)))
        val key = "$share/$temp".lowercase()
        tempLock.withLock { while (!tempFilesInUse.add(key)) tempFreed.await() }
        try {
            return block(temp)
        } catch (e: Exception) {
            val interrupted = Thread.interrupted()
            // best effort: the error that stopped the work says more than one of this cleanup
            runCatching { fs.delete(share, temp) }
            if (interrupted) Thread.currentThread().interrupt()
            throw e
        } finally {
            tempLock.withLock {
                tempFilesInUse -= key
                tempFreed.signalAll()
            }
        }
    }

    /*
     * Gives the verified file [temp], whose SHA-256 is [hash], the name [path] and returns the name it got. Without
     * [replace] nothing is overwritten: when the name was taken meanwhile, an identical file there is this very one,
     * written before an interruption, and anything else makes this one take a numbered name.
     */
    internal fun takeName(fs: NasFileSystem, share: String, temp: String, path: String, hash: String, replace: Boolean): String {
        if (replace) {
            fs.rename(share, temp, path, replace = true)
            return path
        }
        var target = path
        var attempt = 1
        while (true) {
            try {
                fs.rename(share, temp, target, replace = false)
                return target
            } catch (e: Exception) {
                val taken = takenBy(fs, share, temp, target)
                if (taken == null || attempt++ >= NAME_ATTEMPTS) throw e
                if (!taken.isDirectory && Integrity.remoteSha256(fs, share, target) == hash) {
                    fs.delete(share, temp)
                    return target
                }
                target = nextFreePath(fs, share, path)
            }
        }
    }

    /*
     * After a rename of [from] to [target] failed: what holds the name [target], or null when the name is not the
     * reason of the failure (or the NAS cannot be asked), and the error of the rename stands.
     */
    internal fun takenBy(fs: NasFileSystem, share: String, from: String, target: String): RemoteEntry? =
        runCatching { fs.stat(share, target)?.takeIf { fs.stat(share, from) != null } }.getOrNull()

    /**
     * freePath() - a name that nothing on the NAS uses yet
     * @param fs the file system
     * @param share the share
     * @param path the name wanted
     *
     * Return: [path] itself when free, else the first free "name (2).ext", "name (3).ext"...
     */
    fun freePath(fs: NasFileSystem, share: String, path: String): String {
        if (fs.stat(share, path) == null) return path
        return nextFreePath(fs, share, path)
    }

    /**
     * nextFreePath() - like [freePath] for a [path] already known to be taken, sparing one look on the NAS
     * @param fs the file system
     * @param share the share
     * @param path the name wanted, already taken
     *
     * Return: the first free "name (2).ext", "name (3).ext"...
     */
    fun nextFreePath(fs: NasFileSystem, share: String, path: String): String =
        firstFree(fs, share, path, generateSequence(FIRST_FREE_NUMBER) { it + 1 }.map { it.toString() })

    /**
     * freeCopyPath() - a free name for a copy kept next to [path]
     * @param fs the file system
     * @param share the share
     * @param path the original
     * @param suffix what tells the copy apart, such as "modificato"
     *
     * Return: the first free "name (suffix).ext", "name (suffix 2).ext"...
     */
    fun freeCopyPath(fs: NasFileSystem, share: String, path: String, suffix: String): String =
        firstFree(fs, share, path, sequenceOf(suffix) + generateSequence(FIRST_FREE_NUMBER) { it + 1 }.map { "$suffix $it" })

    /* The first name of "name (suffix).ext", over the endless [suffixes], that nothing on the NAS uses. */
    private fun firstFree(fs: NasFileSystem, share: String, path: String, suffixes: Sequence<String>): String {
        val parent = RemotePath.parent(path)
        val name = RemotePath.name(path)
        return suffixes.map { RemotePath.child(parent, RemotePath.withSuffix(name, it)) }.first { fs.stat(share, it) == null }
    }

    /**
     * sha256() - the SHA-256 of a local file
     * @param file the file
     *
     * Return: the hash in lowercase hex.
     */
    fun sha256(file: File): String = file.inputStream().use { Integrity.sha256(it) }
}
