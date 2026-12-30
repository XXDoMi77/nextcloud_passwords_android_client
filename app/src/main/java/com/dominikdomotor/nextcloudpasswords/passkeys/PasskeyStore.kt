package com.dominikdomotor.nextcloudpasswords.passkeys

import kotlinx.coroutines.withContext
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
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
    /**
     * When it first signed in somewhere, or 0 while it never has. Only the first time is written: a passkey the
     * site never took in is never used, and this is what tells it from the one that works.
     */
    val firstUsed: Long = 0,
    val version: Int = 1,
)

/**
 * The account's passkeys, which are whatever passkeys its password entries carry; see [PasskeyFields].
 *
 * There is no list of passkeys of its own to keep in step. Reading is looking through the entries the app already
 * holds, and saving or deleting one is an ordinary edit of an entry, with everything that brings: it is encrypted
 * like the entry and reaches the other devices with the next sync. A new one waits in an upload queue first, where
 * it already counts as being on its entry; see [keep].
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
     * Keeps [passkey] on [onEntry], or on a new entry when that is null, on this device for now.
     *
     * Nothing here waits for the server. The passkey is written to the upload queue, from where it is listed and
     * usable at once, and [uploadSoon] sends it up. So the site that asked for it is answered in the time it takes
     * to write a file, however slow or far away the server is.
     *
     * @return the entry it is on now, or null when it could not be written, in which case the site must not be
     *   told there is a passkey
     */
    suspend fun keep(passkey: Passkey, onEntry: Password? = suggestedEntry(passkey)): Password? =
        withContext(Dispatchers.IO) {
            runCatching {
                    val fields = onEntry?.let { PasskeyFields.write(it.customFields, passkey) }
                    when {
                        // No entry, or one whose fields cannot be read and so cannot be added to.
                        onEntry == null || fields == null ->
                            repository.queue(
                                PasskeyFields.newEntry(passkey, PasswordGenerator.generate(storageManager.settings.value))
                            )
                        // Itself still waiting to be uploaded: the passkey goes into the queued entry.
                        PendingPasswordStore.isPending(onEntry) ->
                            onEntry.copy(customFields = fields).also { repository.updatePassword(it) }
                        else -> onEntry.also { repository.queue(passkey, it) }
                    }
                }
                .getOrNull()
        }

    /** Sends up what [keep] queued, in the background; what does not get through goes with a later sync. */
    fun uploadSoon() {
        background.launch { if (repository.hasQueued()) repository.sync() }
    }

    /** Whether [passkey] is still only on this device. */
    fun isWaiting(passkey: Passkey): Boolean = repository.waitingPasskey(passkey.id) != null

    /** The entries [passkey] could go on, for a person to choose from, and the one that is the likely answer. */
    fun candidates(passkey: Passkey): List<Password> = PasskeyFields.candidates(passkey, storageManager.passwords.value)

    /** Every entry a passkey could be put on at all, whichever site it is for. */
    fun attachable(): List<Password> =
        storageManager.passwords.value.filter {
            it.editable && !it.trashed && PasskeyFields.read(it.customFields) == null
        }

    fun suggestedEntry(passkey: Passkey): Password? = PasskeyFields.entryFor(passkey, storageManager.passwords.value)

    /** The entries whose passkey for the same account the site has not taken in; see [PasskeyFields.replaceable]. */
    fun replaceable(passkey: Passkey, known: List<String>): List<Password> =
        PasskeyFields.replaceable(passkey, known, storageManager.passwords.value)

    /**
     * Notes on its entry that [passkey] has signed in once, in the background: the sign-in does not wait for it,
     * and a failure costs nothing but the note, which the next sign-in tries again.
     */
    fun markUsed(passkey: Passkey) {
        if (passkey.firstUsed != 0L) return
        val used = passkey.copy(firstUsed = System.currentTimeMillis())
        background.launch {
            val entry =
                storageManager.passwords.value.firstOrNull { PasskeyFields.read(it.customFields)?.id == passkey.id }
                    ?: return@launch
            // Still in the queue: noted there, and it goes up with the passkey.
            if (repository.waitingPasskey(passkey.id) != null) return@launch repository.queue(used, entry)
            val fields = PasskeyFields.write(entry.customFields, used) ?: return@launch
            repository.updatePassword(entry.copy(customFields = fields))
        }
    }

    /** Outlives the screen that asked, which is gone the moment the site has its answer. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
            if (find(passkey.id) != null || keep(passkey) != null) encryptedFileManager.deleteFile(path)
        }
    }
}
