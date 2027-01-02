// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Folder.kt - a folder of the NAS the user added to the app
 *
 * The app shows and reads only these, as on Android: nothing of the NAS appears on its own. No NAS access here.
 */
package io.github.thamichele.smbcommander.desktop.data

import io.github.thamichele.smbcommander.core.NasShares
import io.github.thamichele.smbcommander.core.RemotePath

/** A whole share ([path] is empty) or a folder inside one. */
data class Folder(val share: String, val path: String) {
    val name: String get() = if (path.isEmpty()) share else RemotePath.name(path)

    /** Where it is, as the user reads it: "Multimedia / Foto". */
    val shown: String get() = NasShares.display(share, path)

    /** The form it is typed and saved in: "Multimedia/Foto". */
    val fullPath: String get() = if (path.isEmpty()) share else "$share/$path"

    companion object {
        private const val SCHEME = "smb://"

        /**
         * parse() - reads a folder typed by the user
         * @param input "Multimedia/Foto", "Backup$\\vecchi" or "smb://nas/Backup$"
         *
         * Return: the folder, or null when the input names none.
         */
        fun parse(input: String): Folder? {
            val text = input.trim()
            val isAddress = text.startsWith(SCHEME, ignoreCase = true)
            val clean = RemotePath.normalize(if (isAddress) text.drop(SCHEME.length).substringAfter('/', "") else text)
            if (clean.isEmpty()) return null
            return Folder(clean.substringBefore('/'), clean.substringAfter('/', ""))
        }
    }
}
