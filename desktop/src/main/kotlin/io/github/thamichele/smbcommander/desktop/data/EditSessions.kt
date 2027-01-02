// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * EditSessions.kt - files of the NAS opened with the programs of the PC, and their changes sent back
 *
 * Each opened file has a private folder with its local copy and a note of the version it came from, so changes are
 * sent back also after a restart of the app. What may be overwritten is decided by EditSync, in core.
 */
package io.github.thamichele.smbcommander.desktop.data

import io.github.thamichele.smbcommander.core.EditSession
import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.SyncDecision
import java.io.File
import java.util.UUID

/** The files open for editing of the NAS [serverId], kept under [root]. Not for concurrent use: one caller at a time. */
class EditSessions(private val root: File, private val serverId: String) {

    /** What one look at the open files did: [sent] are the names uploaded, [notes] what the user must know. */
    data class Report(val sent: List<String>, val notes: List<String>)

    private companion object {
        const val NOTE = "session.properties"
        /* The local copy has a folder of its own, so that it can never be mistaken for the note. */
        const val FILES = "file"
        const val COPY_SUFFIX = "modificato"

        /* A file written a moment ago may be still half saved. */
        const val SETTLE_MS = 1_500L

        /* Copies never changed are deleted after this time, at the next start. */
        const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
    }

    private val sessions = load().toMutableList()

    /* Size and date each local copy had when it was last found equal to the NAS: same ones, nothing to hash. */
    private val seen = HashMap<String, Pair<Long, Long>>()

    /**
     * open() - the local copy of a file, downloaded if needed
     * @param entry the file on the NAS, as it is now
     * @param download saves the file under the given name and returns its SHA-256
     *
     * A copy already open is given again when nobody changed the file on the NAS since, so that two programs never
     * work on two copies of it.
     *
     * Context: blocking.
     * Return: the local copy.
     */
    fun open(entry: RemoteEntry, download: (File) -> String): File {
        val known = sessions.firstOrNull { it.share == entry.share && it.path == entry.path && it.localFile.exists() }
        if (known != null && known.remoteSize == entry.size && known.remoteModified == entry.modified) return known.localFile
        val id = UUID.randomUUID().toString()
        val folder = PrivateFiles.makeDir(File(PrivateFiles.makeDir(File(root, id)), FILES))
        val local = File(folder, entry.name)
        val hash = try {
            download(local)
        } catch (e: Exception) {
            File(root, id).deleteRecursively()
            throw e
        }
        val session = EditSession(
            id, entry.share, entry.path, local, hash, entry.size, entry.modified, System.currentTimeMillis(),
        )
        write(session)
        sessions += session
        return local
    }

    /**
     * sync() - sends back the files changed on the PC
     * @param fs the file system
     * @param now the time
     *
     * A file changed on the NAS too is never overwritten: the local version goes next to it as "name (modificato)".
     * One that fails is tried again at the next call, and does not stop the others.
     *
     * Context: blocking; stops with InterruptedException when the thread is interrupted.
     * Return: what was done.
     */
    fun sync(fs: NasFileSystem, now: Long = System.currentTimeMillis()): Report {
        val sent = mutableListOf<String>()
        val notes = mutableListOf<String>()
        for (session in sessions.toList()) {
            if (!hasChanged(session, now)) continue
            try {
                syncOne(fs, session, sent, notes)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                notes += "«${RemotePath.name(session.path)}» non è ancora sul NAS, riprovo da solo: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return Report(sent, notes)
    }

    /* True when the local copy is worth a hash: there, not being written right now, not the one already seen. */
    private fun hasChanged(session: EditSession, now: Long): Boolean {
        val file = session.localFile
        if (!file.isFile || now - file.lastModified() in 0 until SETTLE_MS) return false
        return seen[session.id] != stamp(file)
    }

    private fun stamp(file: File) = file.length() to file.lastModified()

    private fun syncOne(fs: NasFileSystem, session: EditSession, sent: MutableList<String>, notes: MutableList<String>) {
        // taken before the hash: a change that comes later gives another stamp, and is seen at the next look
        val stamp = stamp(session.localFile)
        val hash = EditSync.sha256(session.localFile)
        if (hash != session.baseHash) {
            val name = RemotePath.name(session.path)
            val (target, note) = when (EditSync.decide(session, hash, fs.stat(session.share, session.path))) {
                is SyncDecision.Conflict -> EditSync.freeCopyPath(fs, session.share, session.path, COPY_SUFFIX) to
                    "«$name» era cambiato anche sul NAS: la tua versione è salvata accanto, come «$COPY_SUFFIX»"
                SyncDecision.RemoteMissing -> session.path to "«$name» non era più sul NAS: l'ho rimesso al suo posto"
                else -> session.path to null
            }
            val local = session.localFile
            val written = EditSync.safeUpload(
                fs, session.share, target, local.length(), { local.inputStream() }, replace = note == null,
            )
            replace(session, session.copy(
                path = written.path, baseHash = hash, remoteSize = written.size, remoteModified = written.modified,
            ))
            if (note == null) sent += name else notes += note
        }
        seen[session.id] = stamp
    }

    /**
     * clear() - forgets every open file of this NAS and deletes the local copies
     *
     * Return: nothing.
     */
    fun clear() {
        sessions.forEach { File(root, it.id).deleteRecursively() }
        sessions.clear()
    }

    private fun replace(old: EditSession, new: EditSession) {
        write(new)
        sessions[sessions.indexOf(old)] = new
    }

    private fun write(s: EditSession) = PrivateFiles.write(
        File(File(root, s.id), NOTE),
        mapOf(
            "serverId" to serverId, "share" to s.share, "path" to s.path, "name" to s.localFile.name, "hash" to s.baseHash,
            "size" to s.remoteSize.toString(), "modified" to s.remoteModified.toString(), "opened" to s.openedAt.toString(),
        ),
    )

    /* The sessions of this NAS left by earlier runs; old copies that were never changed go away. */
    private fun load(): List<EditSession> {
        val folders = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        return folders.mapNotNull(::read).filter { s ->
            val isStale = System.currentTimeMillis() - s.openedAt > KEEP_MS &&
                (!s.localFile.exists() || EditSync.sha256(s.localFile) == s.baseHash)
            if (isStale) File(root, s.id).deleteRecursively()
            !isStale
        }
    }

    /* Null for a folder of another NAS or without a readable note: it is left alone, it may hold somebody's changes. */
    private fun read(folder: File): EditSession? {
        val p = PrivateFiles.read(File(folder, NOTE))
        if (p.getProperty("serverId") != serverId) return null
        return EditSession(
            id = folder.name,
            share = p.getProperty("share") ?: return null,
            path = p.getProperty("path") ?: return null,
            localFile = File(File(folder, FILES), RemotePath.name(p.getProperty("name") ?: return null)),
            baseHash = p.getProperty("hash") ?: return null,
            remoteSize = p.getProperty("size")?.toLongOrNull() ?: return null,
            remoteModified = p.getProperty("modified")?.toLongOrNull() ?: return null,
            openedAt = p.getProperty("opened")?.toLongOrNull() ?: return null,
        )
    }
}
