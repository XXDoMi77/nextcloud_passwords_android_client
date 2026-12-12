package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.UUID

/**
 * Passwords that were created on this device and have not reached the server yet.
 *
 * Creating a password used to need the server at that very moment, so one made on a train or behind a dead Wi-Fi was
 * simply lost. Now it waits here and goes up with the next sync that gets through.
 *
 * One file per entry, and deliberately not a list inside the stored document or a single file of its own. The document
 * is written whole by whichever process wrote last, and a single file has the same problem on a smaller scale: adding
 * here and removing after an upload are both read-modify-write. With a file each, adding is creating one and uploading
 * is deleting one, and neither can undo the other.
 */
@Singleton
class PendingPasswordStore @Inject constructor(private val encryptedFileManager: EncryptedFileManager) {

    /** Everything waiting, each carrying the local id it can be addressed by. */
    fun all(): List<Password> =
        encryptedFileManager.list(Keys.PENDING_PASSWORDS_DIRECTORY).mapNotNull { name ->
            runCatching { Gson().fromJson(encryptedFileManager.read(path(name)), Password::class.java) }
                .getOrNull()
                ?.takeIf { it.id == name }
        }

    /** Queues [password] and returns the entry as it is now listed, with its local id and the waiting status. */
    fun add(password: Password): Password {
        val queued = password.copy(id = PENDING_ID_PREFIX + UUID.randomUUID(), status = PENDING_STATUS, editable = true)
        write(queued)
        return queued
    }

    /** Replaces a queued entry after an edit; anything that is not queued is left alone. */
    fun replace(password: Password) {
        if (isPending(password) && encryptedFileManager.exists(path(password.id))) {
            write(password.copy(status = PENDING_STATUS))
        }
    }

    fun remove(password: Password) {
        if (isPending(password)) encryptedFileManager.deleteFile(path(password.id))
    }

    private fun write(password: Password) = encryptedFileManager.store(path(password.id), Gson().toJson(password))

    private fun path(id: String) = "${Keys.PENDING_PASSWORDS_DIRECTORY}/$id"

    companion object {
        /** The server hands out UUIDs, so an id with this prefix can only ever be one of ours. */
        const val PENDING_ID_PREFIX = "pending-"

        /** Outside the server's 0 to 2, so the list can show "waiting" instead of a security rating. */
        const val PENDING_STATUS = 99

        fun isPending(password: Password): Boolean = password.id.startsWith(PENDING_ID_PREFIX)
    }
}
