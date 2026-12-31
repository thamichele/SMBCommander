// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * KeyedLines.kt - small facts about many files, one per line in a text file of the phone
 *
 * What the app learns once about each photo (its shape, what it shows) and must find again at the next start: a key,
 * a tab, a value. New facts are appended, so nothing already written is at risk. The file is read the first time it
 * is needed; whoever owns it calls load() from a background thread first. What keys and values mean is up to the
 * caller.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * A map kept in [file], a "key<tab>value" line each. [decode] gives null for a value it does not understand, and that
 * line is skipped. Past [maxLines] the oldest lines are dropped at the next start: they belong to files changed or
 * deleted long ago. Safe to use from several threads.
 */
class KeyedLines<V : Any>(
    private val file: File,
    private val maxLines: Int = MAX_LINES,
    private val encode: (V) -> String,
    private val decode: (String) -> V?,
) {
    private val values: ConcurrentHashMap<String, V> by lazy(::read)

    /**
     * load() - reads the file now, so that nobody waits for it later
     *
     * Context: blocking the first time; meant for a background thread.
     * Return: nothing.
     */
    fun load() {
        values
    }

    /**
     * get() - the value of a key
     * @param key the key
     *
     * Context: waits for the file to be read when load() has not finished yet.
     * Return: the value, or null when the key is not known.
     */
    operator fun get(key: String): V? = values[key]

    /**
     * put() - remembers a value, also in the file
     * @param key the key, without tabs or line breaks
     * @param value the value
     *
     * A file that cannot be written (storage full) only means learning the value again at the next start.
     *
     * Context: writes a line to the storage of the phone.
     * Return: true when the key is new; a key already known keeps its value.
     */
    @Synchronized
    fun put(key: String, value: V): Boolean {
        if (values.putIfAbsent(key, value) != null) return false
        runCatching { file.appendText(lineOf(key, encode(value))) }
        return true
    }

    /**
     * clear() - forgets everything and deletes the file
     *
     * Return: nothing.
     */
    @Synchronized
    fun clear() {
        values.clear()
        file.delete()
    }

    /* Private: the file as a map; an unreadable file counts as empty, its facts are learnt again. */
    private fun read(): ConcurrentHashMap<String, V> {
        val found = ConcurrentHashMap<String, V>()
        runCatching {
            if (!file.exists()) return found
            val lines = file.readLines()
            // a last line without its end was cut while being written: its value may be wrong
            val whole = if (endsWithLineBreak()) lines else lines.dropLast(1)
            val kept = whole.takeLast(maxLines)
            for (line in kept) {
                val key = line.substringBefore(SEPARATOR, "")
                val value = decode(line.substringAfter(SEPARATOR))
                if (key.isNotEmpty() && value != null) found[key] = value
            }
            if (kept.size < lines.size) rewrite(kept)
        }
        return found
    }

    private fun endsWithLineBreak(): Boolean = RandomAccessFile(file, "r").use {
        if (it.length() == 0L) return true
        it.seek(it.length() - 1)
        it.read() == '\n'.code
    }

    /* Private: replaces the file in one step, so a crash leaves the old one or the new one, never half of it. */
    private fun rewrite(lines: List<String>) {
        val temp = File(file.path + TEMP_SUFFIX)
        temp.bufferedWriter().use { out -> lines.forEach { out.write(it + "\n") } }
        if (!temp.renameTo(file)) temp.delete()
    }

    private fun lineOf(key: String, value: String): String = "$key$SEPARATOR$value\n"

    private companion object {
        const val SEPARATOR = '\t'
        const val TEMP_SUFFIX = ".new"

        /* About 10 MB of text: far more photos than a phone's gallery shows. */
        const val MAX_LINES = 200_000
    }
}
