// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MemoryNas.kt - a NAS in memory for the tests, backed by a temporary folder of the PC
 *
 * Each share is a folder under [root]. Only for tests: no locking and no checks of its own.
 */
package io.github.thamichele.smbcommander.desktop

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import io.github.thamichele.smbcommander.core.NasException
import io.github.thamichele.smbcommander.core.NasFileSystem
import io.github.thamichele.smbcommander.core.Progress
import io.github.thamichele.smbcommander.core.RandomReader
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.core.RemotePath
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

class MemoryNas(val root: File) : NasFileSystem {
    /** Set to make every upload fail, as when the network drops. */
    var isOffline = false

    /** Shares the user may not open, as a NAS answers after a good sign-in. */
    var forbidden = emptySet<String>()

    /** The folders read so far. */
    val listed = mutableListOf<String>()

    fun file(share: String, path: String) = File(File(root, share), path)

    private fun entry(share: String, path: String): RemoteEntry {
        val f = file(share, path)
        return RemoteEntry(share, RemotePath.normalize(path), f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    }

    override fun listShares() = root.list().orEmpty().sorted()
    override fun list(share: String, path: String): List<RemoteEntry> {
        if (share in forbidden) {
            throw SMBApiException(NtStatus.STATUS_ACCESS_DENIED.value, SMB2MessageCommandCode.SMB2_TREE_CONNECT, "no", null)
        }
        listed += "$share/$path"
        return file(share, path).list()?.map { entry(share, RemotePath.child(path, it)) } ?: throw NasException("non c'è")
    }
    override fun stat(share: String, path: String) = if (file(share, path).exists()) entry(share, path) else null
    override fun openRead(share: String, path: String): InputStream = file(share, path).inputStream()
    override fun download(share: String, path: String, out: OutputStream, progress: Progress) {
        openRead(share, path).use { it.copyTo(out) }
    }
    override fun upload(share: String, path: String, input: InputStream, length: Long, progress: Progress) {
        if (isOffline) throw NasException("rete caduta")
        file(share, path).outputStream().use { input.copyTo(it) }
    }
    override fun createDirectory(share: String, path: String) { Files.createDirectory(file(share, path).toPath()) }
    override fun delete(share: String, path: String) { file(share, path).deleteRecursively() }
    override fun deleteIfEmpty(share: String, path: String) = file(share, path).delete()
    override fun rename(share: String, from: String, to: String, replace: Boolean) {
        if (!replace && file(share, to).exists()) throw NasException("nome già usato")
        if (!file(share, from).renameTo(file(share, to))) throw NasException("non rinominato")
    }
    override fun openRandom(share: String, path: String): RandomReader = throw UnsupportedOperationException()
    override fun copyFile(fromShare: String, from: String, toShare: String, to: String, progress: Progress): String? {
        file(fromShare, from).copyTo(file(toShare, to), overwrite = true)
        return null
    }
    override fun close() = Unit
}
