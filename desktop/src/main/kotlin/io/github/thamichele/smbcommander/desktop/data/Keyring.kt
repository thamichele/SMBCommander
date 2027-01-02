// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Keyring.kt - the password of the NAS in the keyring of the desktop (GNOME Keyring, KWallet, KeePassXC)
 *
 * Talks to the Secret Service through secret-tool, of libsecret. Without a keyring nothing is stored anywhere: the
 * app asks for the password at each start.
 */
package io.github.thamichele.smbcommander.desktop.data

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Stores one password per NAS and user. All functions block: the keyring may ask the user to unlock it. */
class Keyring(private val command: String = "secret-tool") {

    private companion object {
        /* Long enough to type the password of the keyring in its own window. */
        const val TIMEOUT_SECONDS = 120L
    }

    /**
     * load() - the stored password
     * @param host address of the NAS
     * @param username user of the NAS
     *
     * Return: the password, or null when there is none or there is no keyring.
     */
    fun load(host: String, username: String): String? =
        run(listOf("lookup") + attributes(host, username))?.takeIf { it.isNotEmpty() }

    /**
     * save() - stores a password, replacing the one there
     * @param host address of the NAS
     * @param username user of the NAS
     * @param password the password; it travels on standard input, as arguments can be read by other processes
     *
     * Return: false when the keyring refused or there is none.
     */
    fun save(host: String, username: String, password: String): Boolean =
        run(listOf("store", "--label=SMBCommander: $username@$host") + attributes(host, username), password) != null

    /**
     * forget() - deletes a stored password
     * @param host address of the NAS
     * @param username user of the NAS
     *
     * Return: nothing; a password that was not there is fine.
     */
    fun forget(host: String, username: String) {
        run(listOf("clear") + attributes(host, username))
    }

    private fun attributes(host: String, username: String) =
        listOf("application", "smbcommander", "host", host, "username", username)

    /* Runs secret-tool and returns what it printed, or null when it is missing, fails or never answers. */
    private fun run(arguments: List<String>, input: String = ""): String? {
        val process = try {
            ProcessBuilder(listOf(command) + arguments).redirectError(ProcessBuilder.Redirect.DISCARD).cleanEnvironment().start()
        } catch (_: IOException) {
            // secret-tool is not installed: same as having no keyring
            return null
        }
        try {
            val output = CompletableFuture.supplyAsync { process.inputStream.use { it.readBytes() }.decodeToString() }
            process.outputStream.use { it.write(input.toByteArray()) }
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) return null
            return output.get()
        } catch (_: IOException) {
            // it ended before reading the password: refused
            return null
        } finally {
            process.destroy()
        }
    }
}

/**
 * cleanEnvironment() - keeps the libraries bundled with the app away from the programs it starts
 *
 * The launcher made by jpackage may set LD_LIBRARY_PATH to the folders of the app.
 *
 * Return: this builder.
 */
fun ProcessBuilder.cleanEnvironment(): ProcessBuilder = apply { environment().remove("LD_LIBRARY_PATH") }
