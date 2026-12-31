package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag

/**
 * The tag that marks an entry as carrying a passkey, for the clients that cannot see the passkey itself.
 *
 * The passkey is in a hidden field, which the web client and the browser extension carry along and show nowhere.
 * A tag they do show, and can list by. So every entry with a passkey gets this one, and loses it with the passkey.
 */
object PasskeyTag {
    /** Not translated: it is one tag for the account, whatever language each of its devices speaks. */
    const val LABEL = "Passkey"

    /** Nextcloud's blue. The server takes no tag without a colour. */
    const val COLOR = "#0082c9"

    /** The account's passkey tag among [tags], or null when it has none yet. Any tag of the name will do. */
    fun find(tags: List<Tag>): Tag? = tags.firstOrNull { it.label.trim().equals(LABEL, ignoreCase = true) }

    /**
     * The entries that carry a passkey and not the tag with [tagId]; with a null id, all that carry a passkey.
     *
     * Only what can be changed on the server: an entry shared without the right to edit is left alone, and one
     * still waiting to be uploaded has no place on the server to hang a tag on yet.
     */
    fun missingOn(entries: List<Password>, tagId: String?): List<Password> =
        entries.filter { entry ->
            entry.editable &&
                !entry.trashed &&
                !PendingPasswordStore.isPending(entry) &&
                PasskeyFields.read(entry.customFields) != null &&
                (tagId == null || tagId !in entry.tags)
        }

    /** The entries that carry the tag with [tagId] and can be changed on the server, for taking it off again. */
    fun carriedBy(entries: List<Password>, tagId: String): List<Password> =
        entries.filter { it.editable && !it.trashed && !PendingPasswordStore.isPending(it) && tagId in it.tags }
}
