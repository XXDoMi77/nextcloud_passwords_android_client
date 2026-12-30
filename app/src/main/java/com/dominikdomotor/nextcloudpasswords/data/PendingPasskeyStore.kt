package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.dominikdomotor.nextcloudpasswords.passkeys.Passkey
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A passkey that is kept on this device and still has to be put on its entry on the server.
 *
 * @property entry the id of the entry it belongs on
 */
data class WaitingPasskey(val passkey: Passkey = Passkey(), val entry: String = "")

/**
 * Passkeys made for an entry the server already has, until the server has them too.
 *
 * A site waits for its answer while a passkey is made, and not for long. Putting the passkey on the server first
 * made the site wait for a second server, and a slow one could cost the whole attempt. So the passkey is written
 * here, which takes no time and survives the app being closed, the site is answered, and the upload follows.
 * Until it has, the passkey is laid over its entry wherever the entries are read ([onto]), so it is listed, shown
 * and used like any other.
 *
 * Only for entries that exist on the server. A passkey with an entry of its own is that entry, waiting in the
 * queue of new passwords.
 *
 * One file per passkey, for the reason [PendingPasswordStore] gives.
 */
@Singleton
class PendingPasskeyStore @Inject constructor(private val encryptedFileManager: EncryptedFileManager) {

    fun all(): List<WaitingPasskey> =
        encryptedFileManager.list(Keys.PENDING_PASSKEYS_DIRECTORY).mapNotNull { name ->
            runCatching { Gson().fromJson(encryptedFileManager.read(path(name)), WaitingPasskey::class.java) }
                .getOrNull()
                ?.takeIf { it.passkey.id == name && it.entry.isNotEmpty() }
        }

    fun find(passkeyId: String): WaitingPasskey? = all().firstOrNull { it.passkey.id == passkeyId }

    /** Queues [passkey] for the entry with id [entry]; one already queued under the same id is replaced. */
    fun add(passkey: Passkey, entry: String) =
        encryptedFileManager.store(path(passkey.id), Gson().toJson(WaitingPasskey(passkey, entry)))

    fun remove(passkeyId: String) {
        if (encryptedFileManager.exists(path(passkeyId))) encryptedFileManager.deleteFile(path(passkeyId))
    }

    /** Drops what waited for [uploaded] if the entry went up carrying it; an upload without it settles nothing. */
    fun settle(uploaded: Password) {
        val carried = PasskeyFields.read(uploaded.customFields)?.id ?: return
        all().filter { it.entry == uploaded.id && it.passkey.id == carried }.forEach { remove(it.passkey.id) }
    }

    /** [entries] as they will be once everything waiting is uploaded. */
    fun onto(entries: List<Password>): List<Password> = overlay(entries, all())

    private fun path(id: String) = "${Keys.PENDING_PASSKEYS_DIRECTORY}/$id"

    companion object {
        /**
         * [entries] with each of [waiting] on the entry it is for.
         *
         * An entry whose fields cannot be read is left as it is, as [PasskeyFields.write] leaves it; the passkey
         * then gets an entry of its own when it is uploaded.
         */
        fun overlay(entries: List<Password>, waiting: List<WaitingPasskey>): List<Password> {
            if (waiting.isEmpty()) return entries
            val byEntry = waiting.associateBy { it.entry }
            return entries.map { entry ->
                val fields = byEntry[entry.id]?.let { PasskeyFields.write(entry.customFields, it.passkey) }
                if (fields == null) entry else entry.copy(customFields = fields)
            }
        }
    }
}
