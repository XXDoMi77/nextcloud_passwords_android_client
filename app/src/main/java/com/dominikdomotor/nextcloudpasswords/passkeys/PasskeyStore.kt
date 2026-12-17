package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.data.ApiResult
import com.dominikdomotor.nextcloudpasswords.data.PasswordRepository
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.dominikdomotor.nextcloudpasswords.managers.PasswordGenerator
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.google.gson.Gson
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A passkey: the private key for one account on one site, and what is needed to offer and use it.
 *
 * @property id what the site knows the passkey by, base64url
 * @property userHandle the site's own id for the account, base64url, handed back with every sign-in
 * @property privateKey the key in PKCS#8, base64url
 * @property version the shape of this record, so a later one can tell an older one apart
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
    val version: Int = 1,
)

/**
 * The account's passkeys, which are whatever passkeys its password entries carry; see [PasskeyFields].
 *
 * There is no list of passkeys of its own to keep in step. Reading is looking through the entries the app already
 * holds, and saving or deleting one is an ordinary edit of an entry, with everything that brings: it is encrypted
 * like the entry, reaches the other devices with the next sync, and waits in the upload queue when made offline.
 */
@Singleton
class PasskeyStore
@Inject
constructor(
    private val storageManager: StorageManager,
    private val repository: PasswordRepository,
    private val encryptedFileManager: EncryptedFileManager,
) {
    val signedIn: Boolean
        get() = storageManager.settings.value.loggedIn

    fun all(): List<Passkey> = storageManager.passwords.value.mapNotNull { PasskeyFields.read(it.customFields) }

    fun find(id: String): Passkey? = all().firstOrNull { it.id == id }

    /** The passkeys a site may be offered: its own, and of those only the ones it asked for if it named any. */
    fun matching(options: WebAuthn.RequestOptions): List<Passkey> =
        all().filter { it.rpId == options.rpId && (options.allowed.isEmpty() || it.id in options.allowed) }

    /**
     * Keeps [passkey] on [onEntry], or on a new entry when that is null.
     *
     * A new entry gets a generated password. The server takes no entry without one, and a random one nobody knows
     * is the honest filler for an account that signs in by passkey: it is not a way in, and it is ready for the
     * day the site asks to have a password set.
     */
    suspend fun add(passkey: Passkey, onEntry: Password? = suggestedEntry(passkey)): ApiResult<Unit> {
        if (onEntry != null) {
            val fields = PasskeyFields.write(onEntry.customFields, passkey) ?: return addAsNewEntry(passkey)
            return repository.updatePassword(onEntry.copy(customFields = fields))
        }
        return addAsNewEntry(passkey)
    }

    /** The entries [passkey] could go on, for a person to choose from, and the one that is the likely answer. */
    fun candidates(passkey: Passkey): List<Password> = PasskeyFields.candidates(passkey, storageManager.passwords.value)

    /** Every entry a passkey could be put on at all, whichever site it is for. */
    fun attachable(): List<Password> =
        storageManager.passwords.value.filter {
            it.editable && !it.trashed && PasskeyFields.read(it.customFields) == null
        }

    fun suggestedEntry(passkey: Passkey): Password? = PasskeyFields.entryFor(passkey, storageManager.passwords.value)

    private suspend fun addAsNewEntry(passkey: Passkey): ApiResult<Unit> {
        val entry =
            Password(
                label = passkey.rpName.ifBlank { passkey.rpId },
                username = passkey.userName,
                password = PasswordGenerator.generate(storageManager.settings.value),
                url = "https://${passkey.rpId}",
                folder = Folder.ROOT_ID,
                customFields = PasskeyFields.write("", passkey).orEmpty(),
            )
        return when (val result = repository.createPassword(entry)) {
            is ApiResult.Success -> ApiResult.Success(Unit)
            is ApiResult.Failure -> result
        }
    }

    /** Takes the passkey off its entry. The entry stays: its password may well still be the way in. */
    suspend fun remove(passkey: Passkey): ApiResult<Unit> {
        val entry =
            storageManager.passwords.value.firstOrNull { PasskeyFields.read(it.customFields)?.id == passkey.id }
                ?: return ApiResult.Success(Unit)
        val fields = PasskeyFields.write(entry.customFields, null) ?: return ApiResult.Success(Unit)
        return repository.updatePassword(entry.copy(customFields = fields))
    }

    /**
     * Moves passkeys from the first trial, which kept them in files on the device, onto entries.
     *
     * One at a time and a file is only deleted once its passkey is on an entry, so a failure half way leaves the
     * rest where they were for the next try.
     */
    suspend fun adoptDeviceOnlyPasskeys() {
        if (!signedIn) return
        encryptedFileManager.list(Keys.PASSKEYS_DIRECTORY).forEach { name ->
            val path = "${Keys.PASSKEYS_DIRECTORY}/$name"
            val passkey =
                runCatching { Gson().fromJson(encryptedFileManager.read(path), Passkey::class.java) }.getOrNull()
            if (passkey == null || passkey.id != name) return@forEach
            if (find(passkey.id) != null || add(passkey) is ApiResult.Success) encryptedFileManager.deleteFile(path)
        }
    }
}
