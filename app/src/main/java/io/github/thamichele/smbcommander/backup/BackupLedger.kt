/*
 * BackupLedger.kt - the private list of photos already saved on the NAS by the backup
 *
 * One key per line in a file of the phone, appended while a backup runs, so an interrupted run resumes where it
 * stopped. It does not know the NAS: a reinstall starts it empty and BackupPlacement recognises what is already
 * there.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.backup

import java.io.File
import java.io.RandomAccessFile

/**
 * Media already saved on the NAS, one key per line in a private file. Append-only while a backup runs, so an
 * interrupted run resumes where it stopped.
 */
class BackupLedger(private val file: File) {

    private var keys: MutableSet<String>? = null

    /**
     * contains() - tells whether a photo is already saved
     * @param key the key of the photo, see MediaItem.key
     *
     * Return: true when it is in the list.
     */
    @Synchronized
    fun contains(key: String): Boolean = load().contains(key)

    /**
     * add() - adds a photo to the list, at once on the phone's storage
     * @param key the key of the photo
     *
     * Return: nothing.
     */
    @Synchronized
    fun add(key: String) {
        if (load().add(key)) file.appendText(key + "\n")
    }

    /**
     * size() - how many photos are in the list
     *
     * Return: the count.
     */
    @Synchronized
    fun size(): Int = load().size

    /**
     * clear() - forgets every photo, e.g. when the backup folder changes
     *
     * Return: nothing.
     */
    @Synchronized
    fun clear() {
        keys = mutableSetOf()
        file.delete()
    }

    private fun load(): MutableSet<String> = keys ?: readKeys().also { keys = it }

    /*
     * A phone switched off in the middle of add() leaves a last line without its end: the next key would be glued to
     * it and both lost. That line is cut away; its photo is recognised on the NAS by BackupPlacement.
     */
    private fun readKeys(): MutableSet<String> {
        if (!file.exists()) return mutableSetOf()
        val text = file.readText()
        val complete = text.substring(0, text.lastIndexOf('\n') + 1)
        if (complete.length < text.length) {
            RandomAccessFile(file, "rw").use { it.setLength(complete.toByteArray().size.toLong()) }
        }
        return complete.lineSequence().filterTo(HashSet()) { it.isNotBlank() }
    }
}
