/*
 * StoppableNasFileSystem.kt - lets a long run stop in the middle of a file
 *
 * Wraps the streams a run reads, from the phone and from the NAS, so that the next read fails once the run has been
 * told to stop. Nothing is interrupted from outside: an interrupt in the middle of an SMB call would drop the
 * connection every other screen shares, and the temporary file of the upload could no longer be deleted.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.CancellationException

/**
 * [fs] whose files stop being read as soon as [isStopped] says so: the read throws CancellationException.
 * Everything else, such as deleting a temporary file, keeps working after the stop.
 */
class StoppableNasFileSystem(
    private val fs: NasFileSystem,
    private val isStopped: () -> Boolean,
) : NasFileSystem by fs {
    override fun openRead(share: String, path: String): InputStream = StoppableInputStream(fs.openRead(share, path), isStopped)
}

/** A stream whose reads throw CancellationException as soon as [isStopped] says so. */
class StoppableInputStream(input: InputStream, private val isStopped: () -> Boolean) : FilterInputStream(input) {

    override fun read(): Int {
        checkRunning()
        return super.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        checkRunning()
        return super.read(b, off, len)
    }

    private fun checkRunning() {
        if (isStopped()) throw CancellationException("lavoro fermato")
    }
}
