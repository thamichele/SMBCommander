// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * LocalTransfers.kt - files and folders between the PC and the NAS
 *
 * Every file is checked by SHA-256 and written under a temporary name first, on both sides. Copies between folders
 * of the NAS are the job of Transfers in core.
 */
package io.github.thamichele.smbcommander.desktop.data

import io.github.thamichele.smbcommander.core.Conflict
import io.github.thamichele.smbcommander.core.EditSync
import io.github.thamichele.smbcommander.core.Integrity
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import io.github.thamichele.smbcommander.core.TransferLog
import io.github.thamichele.smbcommander.core.Transfers
import io.github.thamichele.smbcommander.core.makeDirs
import io.github.thamichele.smbcommander.desktop.Config
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Uploads and downloads. All functions block and stop with InterruptedException when their thread is interrupted. */
class LocalTransfers(private val fs: NasFileSystem, private val listener: Transfers.Listener) {

    /**
     * upload() - sends files and folders of the PC into a folder of the NAS
     * @param sources files and folders
     * @param share the share
     * @param dir destination folder
     * @param conflict what to do with names already taken
     * @param log what an earlier run already did: a retry does not send it again
     *
     * Return: what was left out, because the NAS forbids its name or because it is a link or a special file.
     */
    fun upload(sources: List<File>, share: String, dir: String, conflict: Conflict, log: TransferLog): List<File> {
        val leftOut = mutableListOf<File>()
        for (source in sources) {
            if (!RemotePath.isValidName(source.name)) {
                leftOut += source
                continue
            }
            val target = log.remember(source.path) {
                Transfers.resolve(fs, null, source.isDirectory, share, dir, source.name, conflict)
            }
            if (source.isDirectory) uploadFolder(source, share, target, conflict, log, leftOut)
            else uploadFile(source, share, target, conflict, log)
        }
        return leftOut
    }

    private fun uploadFolder(
        source: File, share: String, target: String, conflict: Conflict, log: TransferLog, leftOut: MutableList<File>,
    ) {
        fs.makeDirs(share, target)
        val children = source.listFiles() ?: throw IOException("Cartella non leggibile: $source")
        for (child in children.sortedBy { it.name }) {
            val path = RemotePath.child(target, child.name)
            when {
                !RemotePath.isValidName(child.name) -> leftOut += child
                // a link may lead back to a folder above and never end
                Files.isSymbolicLink(child.toPath()) -> leftOut += child
                child.isDirectory -> uploadFolder(child, share, path, conflict, log, leftOut)
                child.isFile -> uploadFile(child, share, path, conflict, log)
                else -> leftOut += child
            }
        }
    }

    private fun uploadFile(source: File, share: String, path: String, conflict: Conflict, log: TransferLog) {
        if (log.has(source.path)) return
        val target = Transfers.fileTarget(fs, share, path, conflict) ?: return log.skip(source.path)
        EditSync.safeUpload(
            fs, share, target, source.length(), { source.inputStream() }, replace = conflict == Conflict.Replace,
        ) { done, total -> listener.onProgress(source.name, done, total) }
        log.finished(source.path)
    }

    /**
     * download() - saves files and folders of the NAS into a folder of the PC
     * @param sources files and folders
     * @param dir destination folder, which exists
     * @param log what an earlier run already did
     *
     * Nothing on the PC is ever overwritten: a name already taken becomes "name (2).ext".
     *
     * Return: nothing.
     */
    fun download(sources: List<RemoteEntry>, dir: File, log: TransferLog) {
        for (source in sources) {
            val target = File(log.remember(source.path) { freeLocal(dir, source.name).path })
            downloadEntry(source, target, log)
        }
    }

    private fun downloadEntry(source: RemoteEntry, target: File, log: TransferLog) {
        if (!source.isDirectory) {
            if (log.has(source.path)) return
            downloadFile(source, target)
            return log.finished(source.path)
        }
        Files.createDirectories(target.toPath())
        for (child in fs.list(source.share, source.path)) downloadEntry(child, File(target, child.name), log)
    }

    /**
     * downloadFile() - saves one file under [target], through a temporary name next to it
     * @param source the file on the NAS
     * @param target where it goes; a file that took the name meanwhile is kept, and this one gets a number
     *
     * Return: the SHA-256 of the file.
     */
    fun downloadFile(source: RemoteEntry, target: File): String {
        val temp = Files.createTempFile(target.absoluteFile.parentFile.toPath(), ".", Config.TEMP_SUFFIX)
        try {
            val hash = Files.newOutputStream(temp).use { out ->
                Integrity.download(fs, source.share, source.path, out) { done, total ->
                    listener.onProgress(source.name, done, total)
                }
            }
            moveToFree(temp.toFile(), target)
            return hash
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /*
     * Files.move() fails instead of overwriting. The saved file stays readable by this user only, as the temporary
     * one was created: what comes from the NAS is not opened to the other users of the PC.
     */
    private fun moveToFree(temp: File, target: File) {
        val free = if (isTaken(target)) freeLocal(target.absoluteFile.parentFile, target.name) else target
        Files.move(temp.toPath(), free.toPath())
    }

    companion object {
        private const val FIRST_FREE_NUMBER = 2
        private const val COPY_BUFFER_BYTES = 64 * 1024

        /**
         * save() - writes a stream into a new file of the PC
         * @param input the bytes; closed at the end
         * @param target the file, in a private folder
         * @param onBytes gets the bytes written so far
         *
         * Context: blocking; stops when the thread is interrupted.
         * Return: nothing; a file left half written by an error is deleted.
         */
        fun save(input: InputStream, target: File, onBytes: (Long) -> Unit) {
            try {
                input.use { source ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        var done = 0L
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                            done += count
                            onBytes(done)
                        }
                    }
                }
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        }

        /**
         * freeLocal() - a name nothing uses in a folder of the PC
         * @param dir the folder
         * @param name the name wanted
         *
         * Return: the file "name", or the first free "name (2).ext", "name (3).ext"...
         */
        fun freeLocal(dir: File, name: String): File {
            val names = sequenceOf(name) +
                generateSequence(FIRST_FREE_NUMBER) { it + 1 }.map { RemotePath.withSuffix(name, it.toString()) }
            return names.map { File(dir, it) }.first { !isTaken(it) }
        }

        /* A link that leads nowhere takes its name too. */
        private fun isTaken(file: File): Boolean = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
    }
}
