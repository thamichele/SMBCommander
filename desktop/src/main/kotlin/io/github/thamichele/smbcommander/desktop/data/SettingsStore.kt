// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * SettingsStore.kt - what the app remembers on the PC, except the password
 *
 * One private property file. The password goes to the keyring of the desktop (Keyring.kt), never here.
 */
package io.github.thamichele.smbcommander.desktop.data

import java.io.File

/** What the app remembers between two starts. */
data class Settings(
    val host: String = "",
    val username: String = "",
    val domain: String = "",
    /** Identity of the paired NAS, see ServerIdentity in core. */
    val serverId: String = "",
    /** Shares the NAS does not announce, added by name. */
    val hiddenShares: List<String> = emptyList(),
    val isDark: Boolean = false,
)

/** Reads and writes [Settings] in [dir]. */
class SettingsStore(private val dir: File) {
    private val file = File(dir, "settings.properties")

    /**
     * load() - the saved settings
     *
     * Return: them, or the default ones at the first start.
     */
    fun load(): Settings {
        val p = PrivateFiles.read(file)
        fun text(key: String) = p.getProperty(key, "")
        return Settings(
            host = text("host"),
            username = text("username"),
            domain = text("domain"),
            serverId = text("serverId"),
            // SMB forbids '/' in share names: it can only be the separator
            hiddenShares = text("hiddenShares").split('/').filter { it.isNotBlank() },
            isDark = text("dark").toBoolean(),
        )
    }

    /**
     * save() - replaces the saved settings
     * @param settings the new ones
     *
     * Return: nothing.
     */
    fun save(settings: Settings) {
        PrivateFiles.makeDir(dir)
        PrivateFiles.write(
            file,
            mapOf(
                "host" to settings.host,
                "username" to settings.username,
                "domain" to settings.domain,
                "serverId" to settings.serverId,
                "hiddenShares" to settings.hiddenShares.joinToString("/"),
                "dark" to settings.isDark.toString(),
            ),
        )
    }
}
