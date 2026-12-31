/*
 * PendingWrites.kt - files other apps write through the file picker, kept until they reach the NAS
 *
 * Each written file is a private copy in a folder of its own, with a note of where it belongs. The note outlives the
 * process, so a file closed just before Android stopped the app is still sent at the next start. Uploading is
 * NasDocumentsProvider's job.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.data

import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.RemotePath
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The copies being written by other apps, one folder each under [root], in the private cache of the app. */
class PendingWrites(private val root: File) {

    /* Folders made by this run of the app: never taken for leftovers, even when a file is opened right at start. */
    private val ownFolders: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** A copy just made, not yet handed to the other app. */
    class Draft(private val dir: File, val local: File) {

        /**
         * describe() - writes down where the copy belongs
         * @param share the share of the file on the NAS
         * @param path the file on the NAS
         * @param baseHash SHA-256 of the copy before the other app writes into it
         * @param baseModified when the file on the NAS was last written, 0 when it is new
         *
         * Return: the copy, ready to be written.
         */
        fun describe(share: String, path: String, baseHash: String, baseModified: Long): Write {
            val note = JSONObject().put("share", share).put("path", path).put("file", local.name)
                .put("baseHash", baseHash).put("baseModified", baseModified)
            File(dir, NOTE).writeText(note.toString())
            return Write(dir, local, share, path, baseHash, baseModified)
        }

        /**
         * discard() - deletes the copy
         *
         * Return: nothing.
         */
        fun discard() {
            dir.deleteRecursively()
        }
    }

    /** A copy another app writes, or wrote, into. */
    class Write(
        private val dir: File,
        val local: File,
        val share: String,
        val path: String,
        private val baseHash: String,
        val baseModified: Long,
    ) {
        /** The other app said it was done: without it the copy may be cut short. */
        val isClosed: Boolean get() = File(dir, CLOSED).exists()

        /**
         * markClosed() - remembers that the other app closed the file
         *
         * Return: nothing.
         */
        fun markClosed() {
            File(dir, CLOSED).createNewFile()
        }

        /**
         * hasChanged() - tells whether the other app wrote anything new
         *
         * Context: blocking, reads the whole copy.
         * Return: true when the copy differs from what it was at first.
         */
        fun hasChanged(): Boolean = local.exists() && EditSync.sha256(local) != baseHash

        /**
         * discard() - deletes the copy: it reached the NAS, or is not wanted any more
         *
         * Return: nothing.
         */
        fun discard() {
            dir.deleteRecursively()
        }
    }

    /**
     * create() - a new empty place for a file another app is about to write
     * @param name the name of the file
     *
     * Return: the place; [Draft.local] does not exist yet.
     */
    fun create(name: String): Draft {
        val id = UUID.randomUUID().toString()
        ownFolders += id
        val dir = File(root, id)
        // in a folder of its own, so no file name can meet the notes
        val content = File(dir, CONTENT).apply { mkdirs() }
        return Draft(dir, File(content, name.ifEmpty { "file" }))
    }

    /**
     * left() - the copies an earlier run of the app left behind
     *
     * Those without a readable note were never handed to another app: they are deleted.
     *
     * Context: blocking; call it once at start.
     * Return: the copies, closed or not.
     */
    fun left(): List<Write> = root.listFiles().orEmpty().filter { it.name !in ownFolders }.mapNotNull { dir ->
        runCatching { read(dir) }.onFailure { dir.deleteRecursively() }.getOrNull()
    }

    private fun read(dir: File): Write {
        val note = JSONObject(File(dir, NOTE).readText())
        val local = File(File(dir, CONTENT), RemotePath.name(note.getString("file")))
        return Write(dir, local, note.getString("share"), note.getString("path"), note.getString("baseHash"), note.getLong("baseModified"))
    }

    private companion object {
        const val CONTENT = "content"
        const val NOTE = "note.json"
        const val CLOSED = "closed"
    }
}
