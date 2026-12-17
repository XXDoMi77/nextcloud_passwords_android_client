package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import java.net.URI

/**
 * Where a login captured by autofill can go: onto an entry there already is, or into a new one.
 *
 * A captured login is often a changed password for an account that is stored already, and saving it as a second
 * entry leaves the old password to be filled next time. Which entry it belongs to is not something to guess where
 * a site has several accounts, so this only finds the ones in question and says which is the likely one; a person
 * picks. Kept free of Android types so it can be unit tested.
 */
object SaveTargets {
    /** What a save onto an existing entry would change. */
    enum class Field {
        USERNAME,
        PASSWORD,
        URL,
    }

    /** The entries [draft] could be an update of: for its site or app, changeable, the [suggested] one first. */
    fun candidates(draft: Password, entries: List<Password>): List<Password> {
        val matching = entries.filter { it.editable && !it.trashed && sameTarget(it.url, draft.url) }
        val likely = suggested(draft, matching)
        return matching.sortedByDescending { it.id == likely?.id }
    }

    /**
     * The entry that is probably meant: the one with the draft's user name, or the only one there is when the form
     * gave no user name. Anything less clear has no likely answer.
     */
    fun suggested(draft: Password, candidates: List<Password>): Password? =
        if (draft.username.isBlank()) candidates.singleOrNull()
        else candidates.singleOrNull { it.username.equals(draft.username, ignoreCase = true) }

    /**
     * [existing] as it would be after taking [draft] in: its password, and its user name where the form had one.
     *
     * The address is taken over only where the entry's own does not lead to the form's site or app. That is the
     * entry somebody had to search for, and its address is why it was not offered: left as it is, it would not be
     * offered for filling next time either. An address that does lead there stays, path and port included.
     */
    fun merged(existing: Password, draft: Password): Password =
        existing.copy(
            password = draft.password,
            username = draft.username.ifBlank { existing.username },
            url = if (draft.url.isBlank() || sameTarget(existing.url, draft.url)) existing.url else draft.url,
        )

    fun changed(before: Password, after: Password): Set<Field> =
        setOfNotNull(
            Field.USERNAME.takeIf { before.username != after.username },
            Field.PASSWORD.takeIf { before.password != after.password },
            Field.URL.takeIf { before.url != after.url },
        )

    private fun sameTarget(entryUrl: String, draftUrl: String): Boolean {
        if (draftUrl.isBlank() || entryUrl.isBlank()) return false
        // An app's address is the app, and is the same or it is not.
        if (PasswordUrls.appPackage(draftUrl) != null) return entryUrl.trim() == draftUrl.trim()
        val host = runCatching { URI(draftUrl.trim()).host }.getOrNull() ?: return false
        return PasskeyFields.servesSite(entryUrl, host)
    }
}
