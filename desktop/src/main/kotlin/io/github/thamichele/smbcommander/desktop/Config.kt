// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Config.kt - constants and folders of the Linux app
 *
 * Follows the XDG rules for where settings and temporary copies live. Holds no state and touches no file.
 */
package io.github.thamichele.smbcommander.desktop

import java.io.File
import java.util.Properties

/** Name, version and folders of the app. */
object Config {
    const val APP_NAME = "SMBCommander"
    private const val DIR_NAME = "smbcommander"
    private const val VERSION_FILE = "/smbcommander-version.properties"

    /** Names of temporary files written by the app end like this, on the PC as on the NAS. */
    const val TEMP_SUFFIX = ".smbcommander-tmp"

    /** The version, written by the build: gradle.properties is the only place where it is set. */
    val version: String by lazy {
        val stream = Config::class.java.getResourceAsStream(VERSION_FILE) ?: error("$VERSION_FILE manca dal pacchetto")
        stream.use { Properties().apply { load(it) } }.getProperty("version")
    }

    /**
     * settingsDir() - where the settings live
     * @param env the environment variables
     *
     * Return: $XDG_CONFIG_HOME/smbcommander, or ~/.config/smbcommander.
     */
    fun settingsDir(env: Map<String, String> = System.getenv()): File = xdg(env, "XDG_CONFIG_HOME", ".config")

    /**
     * stateDir() - where the files opened for editing live
     * @param env the environment variables
     *
     * Not the cache folder: a change not yet sent to the NAS must survive a cleaner that empties caches.
     *
     * Return: $XDG_STATE_HOME/smbcommander, or ~/.local/state/smbcommander.
     */
    fun stateDir(env: Map<String, String> = System.getenv()): File = xdg(env, "XDG_STATE_HOME", ".local/state")

    /**
     * cacheDir() - where the small copies of photos and videos live
     * @param env the environment variables
     *
     * Return: $XDG_CACHE_HOME/smbcommander, or ~/.cache/smbcommander. Losing what is inside only costs time.
     */
    fun cacheDir(env: Map<String, String> = System.getenv()): File = xdg(env, "XDG_CACHE_HOME", ".cache")

    /* The XDG rules say that a relative path in these variables must be ignored. */
    private fun xdg(env: Map<String, String>, variable: String, fallback: String): File {
        val base = env[variable]?.let(::File)?.takeIf { it.isAbsolute } ?: File(System.getProperty("user.home"), fallback)
        return File(base, DIR_NAME)
    }
}
