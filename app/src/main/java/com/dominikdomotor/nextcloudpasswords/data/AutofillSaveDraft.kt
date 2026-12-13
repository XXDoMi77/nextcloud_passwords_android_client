package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The login the autofill service captured when the user chose "Save", parked until a screen can show it.
 *
 * A file of its own, encrypted like the rest, because the service runs in another process and the review screen is
 * opened by the system afterwards. That hand-over can fail: the system opens the review screen through the app that
 * was being filled, and if that app's window has gone by then, nothing opens. The draft is then still here, and the
 * app offers it the next time it is opened rather than losing the login without a word.
 */
@Singleton
class AutofillSaveDraft @Inject constructor(private val files: EncryptedFileManager) {
    fun park(login: Password) = files.store(Keys.AUTOFILL_SAVE_DRAFT, Gson().toJson(login))

    /** Reads the draft and removes it, so a password does not outlive the one screen that needs it. */
    fun take(): Password? = read().also { discard() }

    /**
     * The draft, if it has been lying there for at least [minAgeMillis].
     *
     * The age is what tells a forgotten draft from one whose review screen is about to open.
     */
    fun forgotten(minAgeMillis: Long = FORGOTTEN_AFTER_MILLIS): Password? {
        if (!files.exists(Keys.AUTOFILL_SAVE_DRAFT)) return null
        val age = System.currentTimeMillis() - files.lastModified(Keys.AUTOFILL_SAVE_DRAFT)
        return if (age >= minAgeMillis) read() else null
    }

    fun discard() = files.deleteFile(Keys.AUTOFILL_SAVE_DRAFT)

    private fun read(): Password? {
        if (!files.exists(Keys.AUTOFILL_SAVE_DRAFT)) return null
        return runCatching { Gson().fromJson(files.read(Keys.AUTOFILL_SAVE_DRAFT), Password::class.java) }
            .getOrNull()
            ?.takeIf { it.password.isNotBlank() }
    }

    private companion object {
        const val FORGOTTEN_AFTER_MILLIS = 10_000L
    }
}
