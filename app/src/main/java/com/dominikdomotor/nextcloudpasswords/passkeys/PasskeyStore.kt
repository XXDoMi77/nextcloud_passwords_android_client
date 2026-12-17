package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A passkey: the private key for one account on one site, and what is needed to offer and use it.
 *
 * @property id what the site knows the passkey by, base64url
 * @property userHandle the site's own id for the account, base64url, handed back with every sign-in
 * @property privateKey the key in PKCS#8, base64url
 */
data class Passkey(
    val id: String = "",
    val rpId: String = "",
    val rpName: String = "",
    val userHandle: String = "",
    val userName: String = "",
    val userDisplayName: String = "",
    val privateKey: String = "",
    val created: Long = 0,
)

/**
 * The passkeys kept on this device, encrypted like everything else the app stores.
 *
 * On the device only, for now: this is the trial that finds out whether sites accept passkeys made here, before a
 * format for keeping them on the server is settled. One file each, for the reason [PendingPasswordStore] gives.
 */
@Singleton
class PasskeyStore @Inject constructor(private val encryptedFileManager: EncryptedFileManager) {
    fun all(): List<Passkey> =
        encryptedFileManager.list(Keys.PASSKEYS_DIRECTORY).mapNotNull { name ->
            runCatching { Gson().fromJson(encryptedFileManager.read(path(name)), Passkey::class.java) }
                .getOrNull()
                ?.takeIf { it.id == name }
        }

    fun find(id: String): Passkey? = all().firstOrNull { it.id == id }

    /** The passkeys a site may be offered: its own, and of those only the ones it asked for if it named any. */
    fun matching(options: WebAuthn.RequestOptions): List<Passkey> =
        all().filter { it.rpId == options.rpId && (options.allowed.isEmpty() || it.id in options.allowed) }

    fun add(passkey: Passkey) = encryptedFileManager.store(path(passkey.id), Gson().toJson(passkey))

    fun remove(passkey: Passkey) = encryptedFileManager.deleteFile(path(passkey.id))

    private fun path(id: String) = "${Keys.PASSKEYS_DIRECTORY}/$id"
}
