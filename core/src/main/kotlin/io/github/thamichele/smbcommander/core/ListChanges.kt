/*
 * ListChanges.kt - changes to a list kept on the NAS that are still to be written there
 *
 * The quick cleanup collects here the lines to add to, or take out of, its lists (kept photos, deleted photos) and
 * writes them now and then in one go. No I/O: reading and writing the lists is the job of KeptPhotos and
 * DeletedPhotos.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

/**
 * The lines to add and to take out, the last choice about each line being the one that counts. A change stays here
 * until [saved] says it reached the NAS, so a failed write loses nothing and a choice made during a write is not
 * mistaken for the one being written.
 *
 * Context: safe to use from any thread.
 */
class ListChanges {

    /** What was still to be written at one moment. */
    data class Pending(val added: Set<String>, val removed: Set<String>) {
        val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty()

        /**
         * applyTo() - a list as it will be once these changes are written
         * @param lines the list as the NAS has it
         *
         * Return: a new set; applying the same changes twice gives the same result.
         */
        fun applyTo(lines: Set<String>): Set<String> = lines - removed + added
    }

    /* For each line, true when it has to be added and false when it has to go. */
    private val wanted = LinkedHashMap<String, Boolean>()

    /**
     * add() - the line must be in the list
     * @param line the line
     *
     * Return: nothing.
     */
    @Synchronized
    fun add(line: String) {
        wanted[line] = true
    }

    /**
     * remove() - the line must not be in the list
     * @param line the line
     *
     * Return: nothing.
     */
    @Synchronized
    fun remove(line: String) {
        wanted[line] = false
    }

    /**
     * pending() - what is still to be written
     *
     * Return: a copy; nothing is forgotten until it comes back through [saved].
     */
    @Synchronized
    fun pending(): Pending {
        val (added, removed) = wanted.entries.partition { it.value }
        return Pending(added.mapTo(LinkedHashSet()) { it.key }, removed.mapTo(LinkedHashSet()) { it.key })
    }

    /**
     * saved() - forgets the changes that reached the NAS
     * @param written what was written, as [pending] gave it
     *
     * Return: nothing; a line whose choice changed during the write stays pending.
     */
    @Synchronized
    fun saved(written: Pending) {
        wanted.entries.removeAll { (line, isAdded) -> line in (if (isAdded) written.added else written.removed) }
    }
}
