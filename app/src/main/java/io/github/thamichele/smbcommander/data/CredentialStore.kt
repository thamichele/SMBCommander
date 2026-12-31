/*
 * CredentialStore.kt - the NAS connection settings kept on the phone, password encrypted
 *
 * The password is encrypted with an AES key that never leaves the Android Keystore. Connecting is NasRepository's
 * job; this file only stores.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.thamichele.smbcommander.core.NasServer
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Another NAS added by the user next to the main one: it shows as one more folder in File. */
data class OtherNas(
    /** Letters and digits, never reused while the NAS is in the list; see NasShares. */
    val id: String,
    /** The name shown for the folder of this NAS. */
    val name: String,
    val server: NasServer,
)

/**
 * Keeps the NAS connection settings on the device. The password is encrypted with an AES key that never leaves the
 * Android Keystore; backups and device-to-device transfers are disabled (manifest and data_extraction_rules.xml), so
 * nothing is copied off the phone.
 */
class CredentialStore(context: Context) {

    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)

    /**
     * hasServer() - tells whether a main NAS is saved
     *
     * Cheap check, without decrypting the password.
     *
     * Return: true when address and password are stored.
     */
    fun hasServer(): Boolean = prefs.contains(KEY_HOST) && prefs.contains(KEY_PASSWORD)

    /**
     * host() - the address of the main NAS alone
     *
     * For screens that only show it: no Keystore round trip for the password.
     *
     * Return: the address, or null when nothing is saved.
     */
    fun host(): String? = prefs.getString(KEY_HOST, null)

    /**
     * user() - the saved user name alone
     *
     * Unlike [load] it decrypts nothing, so it costs nothing on the main thread.
     *
     * Return: the user, "" when nothing is saved.
     */
    fun user(): String = prefs.getString(KEY_USER, "").orEmpty()

    /**
     * load() - the settings of the main NAS, password decrypted
     *
     * Context: blocking: asks the Android Keystore.
     * Return: the settings, or null when nothing is saved or the password cannot be decrypted.
     */
    fun load(): NasServer? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        val password = prefs.getString(KEY_PASSWORD, null)?.let { runCatching { decrypt(it) }.getOrNull() } ?: return null
        return NasServer(
            host = host,
            username = prefs.getString(KEY_USER, "").orEmpty(),
            password = password,
            domain = prefs.getString(KEY_DOMAIN, "").orEmpty(),
            serverId = prefs.getString(KEY_SERVER_ID, "").orEmpty(),
        )
    }

    /**
     * save() - keeps the settings of the main NAS, password encrypted
     * @param server the settings
     *
     * Return: nothing.
     */
    fun save(server: NasServer) {
        prefs.edit()
            .putString(KEY_HOST, server.host)
            .putString(KEY_USER, server.username)
            .putString(KEY_DOMAIN, server.domain)
            .putString(KEY_PASSWORD, encrypt(server.password))
            .putString(KEY_SERVER_ID, server.serverId)
            .apply()
    }

    /**
     * savePairing() - remembers the identity of the main NAS, learnt at its first connection
     * @param serverId the identity, see ServerIdentity
     *
     * Ignored when the NAS was forgotten in the meantime.
     *
     * Return: nothing.
     */
    fun savePairing(serverId: String) {
        if (hasServer()) prefs.edit().putString(KEY_SERVER_ID, serverId).apply()
    }

    /**
     * clear() - forgets the main NAS and every other NAS
     *
     * Return: nothing.
     */
    fun clear() = synchronized(othersLock) {
        prefs.edit().clear().apply()
        others.edit().clear().apply()
    }

    // --- the other NAS --------------------------------------------------------------------------------------------

    private val others = context.getSharedPreferences("other_servers", Context.MODE_PRIVATE)

    /* Held while the list is read, changed and written back: two changes at once would lose one of them. */
    private val othersLock = Any()

    /**
     * otherNas() - the other NAS, in the order they were added
     *
     * A NAS whose password cannot be decrypted now is left out, but stays saved: the Keystore may answer again later.
     *
     * Context: blocking: decrypts every password.
     * Return: the list, possibly empty.
     */
    fun otherNas(): List<OtherNas> = records().mapNotNull(::readOther)

    /**
     * otherNas() - one of the other NAS
     * @param id the NAS
     *
     * Context: blocking: decrypts its password only.
     * Return: the NAS, or null when it is not saved or its password cannot be decrypted.
     */
    fun otherNas(id: String): OtherNas? = record(id)?.let(::readOther)

    /**
     * otherHost() - the address of another NAS, without decrypting its password
     * @param id the NAS
     *
     * Return: the address, or null when it is not saved.
     */
    fun otherHost(id: String): String? = record(id)?.getString(KEY_HOST)

    /**
     * otherNames() - the names of the other NAS by id
     *
     * Without decrypting any password: what the screens need.
     *
     * Return: a map from id to name.
     */
    fun otherNames(): Map<String, String> = records().associate { it.getString(KEY_ID) to it.optString(KEY_NAME) }

    /**
     * saveOther() - adds [nas], or replaces the one with the same id
     * @param nas the NAS with its password in clear: it is encrypted here
     *
     * Return: nothing.
     */
    fun saveOther(nas: OtherNas) {
        val record = toRecord(nas)
        changeRecords { list -> list.filterNot { it.getString(KEY_ID) == nas.id } + record }
    }

    /**
     * saveOtherPairing() - remembers the identity of another NAS, learnt at its first connection
     * @param id the NAS
     * @param serverId its identity
     *
     * Return: nothing.
     */
    fun saveOtherPairing(id: String, serverId: String) = changeRecords { list ->
        list.onEach { if (it.getString(KEY_ID) == id) it.put(KEY_SERVER_ID, serverId) }
    }

    /**
     * removeOther() - forgets another NAS
     * @param id the NAS
     *
     * Return: nothing.
     */
    fun removeOther(id: String) = changeRecords { list -> list.filterNot { it.getString(KEY_ID) == id } }

    /**
     * newOtherId() - a fresh id for another NAS
     *
     * One more than the highest ever given, so a removed NAS never hands its id to a new one.
     *
     * Return: the id, digits only.
     */
    fun newOtherId(): String = synchronized(othersLock) {
        val next = others.getInt(KEY_NEXT_ID, FIRST_OTHER_ID)
        others.edit().putInt(KEY_NEXT_ID, next + 1).apply()
        next.toString()
    }

    /* The other NAS as they are saved, passwords still encrypted. */
    private fun records(): List<JSONObject> {
        val json = others.getString(KEY_LIST, null) ?: return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).map(array::getJSONObject)
    }

    private fun record(id: String): JSONObject? = records().find { it.getString(KEY_ID) == id }

    /*
     * Works on the saved records, never on the decrypted list: a NAS whose password cannot be read at this moment
     * passes through untouched instead of being lost.
     */
    private fun changeRecords(change: (List<JSONObject>) -> List<JSONObject>) = synchronized(othersLock) {
        others.edit().putString(KEY_LIST, JSONArray(change(records())).toString()).apply()
    }

    private fun readOther(o: JSONObject): OtherNas? {
        val password = runCatching { decrypt(o.getString(KEY_PASSWORD)) }.getOrNull() ?: return null
        val server = NasServer(
            host = o.getString(KEY_HOST),
            username = o.optString(KEY_USER),
            password = password,
            domain = o.optString(KEY_DOMAIN),
            serverId = o.optString(KEY_SERVER_ID),
        )
        return OtherNas(o.getString(KEY_ID), o.optString(KEY_NAME), server)
    }

    private fun toRecord(nas: OtherNas): JSONObject = JSONObject()
        .put(KEY_ID, nas.id)
        .put(KEY_NAME, nas.name)
        .put(KEY_HOST, nas.server.host)
        .put(KEY_USER, nas.server.username)
        .put(KEY_DOMAIN, nas.server.domain)
        .put(KEY_PASSWORD, encrypt(nas.server.password))
        .put(KEY_SERVER_ID, nas.server.serverId)

    /*
     * The handle of the key, asked to the Keystore once. lazy lets one thread at a time in: two that created the key
     * together would leave the passwords encrypted with the first one unreadable.
     */
    private val key: SecretKey by lazy { savedKey() ?: createKey() }

    private fun savedKey(): SecretKey? =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build()
        )
    }.generateKey()

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val sealed = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_SIZE))
        }
        return String(cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE), Charsets.UTF_8)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "smbcommander-credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val KEY_HOST = "host"
        const val KEY_USER = "user"
        const val KEY_DOMAIN = "domain"
        const val KEY_PASSWORD = "password"
        const val KEY_SERVER_ID = "server_id"
        const val KEY_LIST = "list"
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_NEXT_ID = "next_id"
        /* The main NAS is number 1 in the user's mind: the others start from 2. */
        const val FIRST_OTHER_ID = 2
    }
}
