// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * PrivateFiles.kt - files only the user of the PC can read
 *
 * Creates folders with mode 0700 and replaces small property files in one step with mode 0600.
 */
package io.github.thamichele.smbcommander.desktop.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

/** Folders and small files closed to the other users of the PC. */
object PrivateFiles {
    private val DIR_MODE = PosixFilePermissions.fromString("rwx------")
    private val FILE_MODE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))

    /**
     * makeDir() - creates a private folder, or closes one already there
     * @param dir the folder
     *
     * Return: [dir].
     */
    fun makeDir(dir: File): File {
        Files.createDirectories(dir.toPath())
        Files.setPosixFilePermissions(dir.toPath(), DIR_MODE)
        return dir
    }

    /**
     * read() - reads a property file
     * @param file the file
     *
     * Return: its content, empty when the file does not exist.
     */
    fun read(file: File): Properties = Properties().apply { if (file.exists()) file.reader().use { load(it) } }

    /**
     * write() - replaces a property file without ever leaving it half written
     * @param file the file, in a folder that exists
     * @param values the new content
     *
     * Return: nothing.
     */
    fun write(file: File, values: Map<String, String>) {
        val temp = Files.createTempFile(file.parentFile.toPath(), file.name, null, FILE_MODE)
        try {
            val properties = Properties().apply { putAll(values) }
            Files.newBufferedWriter(temp).use { properties.store(it, null) }
            Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
