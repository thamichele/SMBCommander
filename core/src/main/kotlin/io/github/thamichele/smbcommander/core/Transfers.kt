/*
 * Transfers.kt - copy and move between folders of the NAS, files or whole folders
 *
 * Decides where each element goes when its name is taken (Conflict), copies through a hidden temporary name, checks
 * every copy by SHA-256 against its original and deletes an original only after its copy matched. TransferLog lets
 * a transfer cut short carry on where it stopped. Running the jobs in the background, with notifications and pause,
 * is the app's TransferQueue, not this file.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What to do when the destination already holds an element with the same name. */
enum class Conflict {
    /** The new one gets " (2)", " (3)"...: nothing is ever overwritten. */
    KeepBoth,

    /** Files are overwritten (only after the new copy is verified); folders are merged. */
    Replace,

    /** Files already there are left alone; folders are merged, adding only what is missing. */
    Skip,
}

/**
 * What a transfer already did. A transfer run again with the same log, after a pause or a dropped connection, carries
 * on where it stopped: files finished are not copied twice, and a "keep both" target keeps the name chosen the first
 * time instead of getting a new number.
 */
class TransferLog {
    private val targets = ConcurrentHashMap<String, String>()
    private val done: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /* What was written, each with the version of the original that was copied, see [Transfers]. */
    private val copied = ConcurrentHashMap<String, String>()
    private val skippedCount = AtomicInteger()

    /** Files left alone because the destination already had them. */
    val skipped: Int get() = skippedCount.get()

    /** Files written to the destination. */
    val written: Int get() = copied.size

    internal fun target(key: String, choose: () -> String): String = targets.getOrPut(key, choose)
    internal fun knownTarget(key: String): String? = targets[key]
    internal fun isDone(key: String) = key in done
    internal fun retarget(key: String, path: String) { targets[key] = path }
    internal fun markCopied(key: String, version: String = "") { copied[key] = version; done += key }
    internal fun wasCopied(key: String, version: String) = copied[key] == version
    internal fun markSkipped(key: String) { if (done.add(key)) skippedCount.incrementAndGet() }

    /**
     * finished() - marks an item handled by something else than [Transfers] (an upload from the phone)
     * @param key what identifies the item in this transfer
     *
     * Return: nothing.
     */
    fun finished(key: String) = markCopied(key)

    /**
     * skip() - marks an item left alone because the destination already had it
     * @param key what identifies the item in this transfer
     *
     * Return: nothing.
     */
    fun skip(key: String) = markSkipped(key)

    /**
     * has() - tells whether an item was already handled in an earlier run
     * @param key what identifies the item in this transfer
     *
     * Return: true when it was written or skipped.
     */
    fun has(key: String) = isDone(key)

    /**
     * remember() - the target of an item, chosen once for every run of the transfer
     * @param key what identifies the item in this transfer
     * @param choose works out the target the first time
     *
     * Return: the target chosen the first time.
     */
    fun remember(key: String, choose: () -> String) = target(key, choose)
}

/**
 * Copy and move between folders of the NAS, files or whole folders. A name already taken is handled as [Conflict]
 * says. Each copied file is compared with its original by SHA-256 before it takes its name, and a move deletes an
 * original only after its copy matched.
 */
object Transfers {

    /** Called with the file being copied, its bytes so far and its size. */
    fun interface Listener {
        /**
         * onProgress() - how far the copy of one file is
         * @param name the file being copied
         * @param done its bytes copied so far
         * @param total its size
         *
         * Context: called on the copying thread.
         * Return: nothing.
         */
        fun onProgress(name: String, done: Long, total: Long)
    }

    private fun key(e: RemoteEntry) = e.share + "/" + e.path

    /* Tells a file from itself after a change: a move deletes only the very version it copied. */
    private fun version(e: RemoteEntry) = "${e.size}/${e.modified}"

    /**
     * resolve() - where an element goes in a folder that may already hold its name
     * @param fs the file system
     * @param source the element moved or copied, to never replace itself; null for something new
     * @param isDirectory the element is a folder
     * @param toShare share of the destination
     * @param toDir destination folder
     * @param name name of the element
     * @param conflict what the user chose for names already taken
     *
     * A folder never replaces a file nor the other way round, and an element never replaces itself.
     *
     * Return: the same path when free or when [conflict] replaces or merges, a numbered one to keep both.
     */
    fun resolve(
        fs: NasFileSystem,
        source: RemoteEntry?,
        isDirectory: Boolean,
        toShare: String,
        toDir: String,
        name: String,
        conflict: Conflict,
    ): String {
        val path = RemotePath.child(toDir, name)
        val existing = fs.stat(toShare, path) ?: return path
        val itself = source != null && source.share == toShare && source.path == existing.path
        val keepBoth = conflict == Conflict.KeepBoth || itself || existing.isDirectory != isDirectory
        return if (keepBoth) EditSync.nextFreePath(fs, toShare, path) else path
    }

    /**
     * fileTarget() - where a new file goes when something may already have its name
     * @param fs the file system
     * @param share the share
     * @param path the name the file would like
     * @param conflict what the user chose for names already taken
     *
     * Used by uploads from the phone and by extractions, where the file does not come from the NAS.
     *
     * Return: [path] when free or replaced, a numbered free path to keep both, or null to leave the file alone.
     */
    fun fileTarget(fs: NasFileSystem, share: String, path: String, conflict: Conflict): String? {
        val existing = fs.stat(share, path) ?: return path
        return when {
            existing.isDirectory -> EditSync.nextFreePath(fs, share, path)
            conflict == Conflict.Skip -> null
            conflict == Conflict.Replace -> path
            else -> EditSync.nextFreePath(fs, share, path)
        }
    }

    /**
     * copy() - copies an element into a folder
     * @param fs the file system
     * @param source the file or folder to copy
     * @param toShare share of the destination
     * @param toDir destination folder
     * @param listener progress of each file
     * @param conflict what to do with names already taken
     * @param log what an earlier run of the same transfer already did
     *
     * Context: blocking; stops with InterruptedException when the thread is interrupted.
     * Return: the path of the copy.
     */
    fun copy(
        fs: NasFileSystem,
        source: RemoteEntry,
        toShare: String,
        toDir: String,
        listener: Listener = Listener { _, _, _ -> },
        conflict: Conflict = Conflict.KeepBoth,
        log: TransferLog = TransferLog(),
    ): String {
        checkNotInside(source, toShare, toDir)
        val target = log.target(key(source)) { resolve(fs, source, source.isDirectory, toShare, toDir, source.name, conflict) }
        Run(fs, toShare, listener, conflict, log).copy(source, target)
        return log.knownTarget(key(source)) ?: target
    }

    /**
     * move() - moves an element into a folder
     * @param fs the file system
     * @param source the file or folder to move
     * @param toShare share of the destination
     * @param toDir destination folder
     * @param listener progress of each file
     * @param conflict what to do with names already taken
     * @param log what an earlier run of the same transfer already did
     *
     * Inside one share it is a rename, instant even for big folders; between shares it is a copy, and an original is
     * deleted only once its copy is complete. With [Conflict.Skip] the files left alone stay where they were, and so
     * does whatever was added or changed in the original folder while it was being copied.
     *
     * Context: blocking.
     * Return: the new path of the element.
     */
    fun move(
        fs: NasFileSystem,
        source: RemoteEntry,
        toShare: String,
        toDir: String,
        listener: Listener = Listener { _, _, _ -> },
        conflict: Conflict = Conflict.KeepBoth,
        log: TransferLog = TransferLog(),
    ): String {
        checkNotInside(source, toShare, toDir)
        if (toShare == source.share && RemotePath.normalize(toDir) == RemotePath.parent(source.path)) return source.path
        // run again after the original is already gone: the earlier run finished the job
        log.knownTarget(key(source))?.let { known -> if (fs.stat(source.share, source.path) == null) return known }
        val target = log.target(key(source)) { resolve(fs, source, source.isDirectory, toShare, toDir, source.name, conflict) }
        val run = Run(fs, toShare, listener, conflict, log)
        if (toShare == source.share) {
            run.rename(source, target, fs.stat(toShare, target))
        } else {
            // the caller's entry may come from an old listing: what is copied, then deleted, is the file as it is now
            val current = fs.stat(source.share, source.path) ?: source
            run.copy(current, target)
            run.deleteCopied(current)
        }
        return log.knownTarget(key(source)) ?: target
    }

    /* One copy or move under way: what every step of it needs. */
    private class Run(
        private val fs: NasFileSystem,
        private val toShare: String,
        private val listener: Listener,
        private val conflict: Conflict,
        private val log: TransferLog,
    ) {

        fun copy(source: RemoteEntry, target: String) {
            if (source.isDirectory) return copyFolder(source, target)
            if (!log.isDone(key(source))) copyFile(source, target, fs.stat(toShare, target))
        }

        private fun copyFolder(source: RemoteEntry, target: String) {
            // one listing of the destination instead of a look at each name; a folder just made holds nothing
            val taken = if (fs.stat(toShare, target) == null) {
                fs.createDirectory(toShare, target)
                emptyMap()
            } else {
                namesIn(target)
            }
            for (child in fs.list(source.share, source.path)) {
                if (log.isDone(key(child))) continue
                val (path, existing) = childTarget(target, child, taken)
                if (child.isDirectory) copyFolder(child, path) else copyFile(child, path, existing)
            }
        }

        /* Copies one file to [target], where [existing] is what already has that name. */
        private fun copyFile(source: RemoteEntry, target: String, existing: RemoteEntry?) {
            val k = key(source)
            val to = when {
                existing == null || conflict == Conflict.Replace -> target
                conflict == Conflict.Skip -> return log.markSkipped(k)
                // only met inside a folder copied again after an interruption: an identical file is the one copied
                // before the stop, anything else is kept next to it
                isSameFile(source, existing) -> return log.markCopied(k, version(source))
                else -> EditSync.nextFreePath(fs, toShare, target)
            }
            val written = copyVerified(source, to)
            if (written != target) log.retarget(k, written)
            log.markCopied(k, version(source))
        }

        /* A move inside one share: renames, merging into a folder that is already there. */
        fun rename(source: RemoteEntry, target: String, existing: RemoteEntry?) {
            when {
                existing == null -> renameToFree(source, target)
                source.isDirectory && existing.isDirectory -> {
                    val taken = namesIn(target)
                    for (child in fs.list(source.share, source.path)) {
                        val (path, clash) = childTarget(target, child, taken)
                        rename(child, path, clash)
                    }
                    // emptied: the folder goes, unless something was left in it
                    fs.removeIfEmpty(source.share, source.path)
                }
                conflict == Conflict.Skip -> log.markSkipped(key(source))
                conflict == Conflict.Replace && !source.isDirectory -> fs.rename(source.share, source.path, target, replace = true)
                else -> renameToFree(source, EditSync.nextFreePath(fs, toShare, target))
            }
        }

        /* Renames to a name seen free; one taken in the meantime is handled as [conflict] says, never overwritten. */
        private fun renameToFree(source: RemoteEntry, target: String) {
            try {
                fs.rename(source.share, source.path, target, replace = false)
            } catch (e: Exception) {
                val taken = EditSync.takenBy(fs, source.share, source.path, target) ?: throw e
                return rename(source, target, taken)
            }
            log.retarget(key(source), target)
        }

        /*
         * The end of a move between shares: deletes only the originals that were copied, and only if they did not
         * change since. What was skipped, added or modified meanwhile stays, with the folders that hold it.
         */
        fun deleteCopied(source: RemoteEntry) {
            if (!source.isDirectory) {
                val now = fs.stat(source.share, source.path) ?: return
                if (log.wasCopied(key(source), version(now))) fs.delete(source.share, source.path)
                return
            }
            for (child in fs.list(source.share, source.path)) {
                if (child.isDirectory) deleteCopied(child)
                else if (log.wasCopied(key(child), version(child))) fs.delete(child.share, child.path)
            }
            fs.removeIfEmpty(source.share, source.path)
        }

        /* What a folder of the destination holds, by name in lowercase: SMB ignores the case of names. */
        private fun namesIn(dir: String): Map<String, RemoteEntry> = fs.list(toShare, dir).associateBy { it.name.lowercase() }

        /*
         * Where [child] goes inside the folder [target], and what already has that name: its own name, unless a file
         * sits where a folder should go or the other way round, which gets a numbered name instead.
         */
        private fun childTarget(target: String, child: RemoteEntry, taken: Map<String, RemoteEntry>): Pair<String, RemoteEntry?> {
            val path = RemotePath.child(target, child.name)
            val clash = taken[child.name.lowercase()] ?: return path to null
            return if (clash.isDirectory == child.isDirectory) path to clash else EditSync.nextFreePath(fs, toShare, path) to null
        }

        private fun isSameFile(source: RemoteEntry, existing: RemoteEntry): Boolean =
            existing.size == source.size &&
                Integrity.remoteSha256(fs, toShare, existing.path) == Integrity.remoteSha256(fs, source.share, source.path)

        /*
         * Copies one file through a hidden temporary name, as uploads do, so a copy cut short never looks like a
         * complete file; the temporary copy takes the name [to] only once its SHA-256 matches the original. Returns
         * the name it took.
         */
        private fun copyVerified(source: RemoteEntry, to: String): String = EditSync.withTempFile(fs, toShare, to) { temp ->
            val streamed = fs.copyFile(source.share, source.path, toShare, temp) { done, total ->
                listener.onProgress(source.name, done, total)
            }
            listener.onProgress("Verifica di ${source.name}", UNKNOWN_SIZE, UNKNOWN_SIZE)
            val original = streamed ?: Integrity.remoteSha256(fs, source.share, source.path)
            if (Integrity.remoteSha256(fs, toShare, temp) != original) {
                throw Integrity.mismatch(source.name, "la copia è diversa dall'originale")
            }
            EditSync.takeName(fs, toShare, temp, to, original, replace = conflict == Conflict.Replace && RemotePath.name(to) == source.name)
        }
    }

    private fun checkNotInside(source: RemoteEntry, toShare: String, toDir: String) {
        if (!source.isDirectory || toShare != source.share) return
        val dir = RemotePath.normalize(toDir)
        if (dir == source.path || dir.startsWith(source.path + "/")) {
            throw NasException("Non puoi mettere «${source.name}» dentro sé stessa")
        }
    }
}
