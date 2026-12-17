package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.data.CustomField
import com.dominikdomotor.nextcloudpasswords.data.CustomFields
import com.dominikdomotor.nextcloudpasswords.data.Domains
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.google.gson.Gson
import java.net.URI

/**
 * Where a passkey lives: in one hidden custom field of the password entry for its site.
 *
 * The server has no notion of passkeys, but it has a field type made for data a client keeps for itself. A field
 * of that type is shown by no client and carried through an edit by the web client and the browser extension,
 * and it is encrypted, shared and trashed with its entry. So the entry for a site holds the account's password
 * and its passkey side by side, and whatever syncs the one syncs the other.
 *
 * One passkey to an entry. A site gives an account one passkey per authenticator, and an entry is one account.
 */
object PasskeyFields {
    /** The field's name. Other clients' own fields are named after the client in the same way. */
    const val LABEL = "npac.passkey"
    const val TYPE = "data"

    /** The passkey kept in [customFields], or null when there is none or it cannot be read. */
    fun read(customFields: String): Passkey? {
        val field = CustomFields.parse(customFields)?.firstOrNull { it.label == LABEL && it.type == TYPE } ?: return null
        return runCatching { Gson().fromJson(field.value, Passkey::class.java) }
            .getOrNull()
            ?.takeIf { it.id.isNotEmpty() && it.privateKey.isNotEmpty() && it.rpId.isNotEmpty() }
    }

    /**
     * [customFields] with [passkey] in it, or without one when [passkey] is null.
     *
     * Every other field stays as and where it was. Null when the fields cannot be read: writing then would replace
     * what is there with only what this understood.
     */
    fun write(customFields: String, passkey: Passkey?): String? {
        val others = (CustomFields.parse(customFields) ?: return null).filterNot { it.label == LABEL && it.type == TYPE }
        val own = passkey?.let { CustomField(LABEL, TYPE, Gson().toJson(it)) }
        return CustomFields.serialize(others + listOfNotNull(own))
    }

    /**
     * The entry a new passkey belongs with: the one for the same site and the same account, if exactly one fits.
     *
     * The account has to match by name. A second entry for a site is a second account there, and putting one
     * account's passkey on another's entry would show it under the wrong login. An entry that already has a
     * passkey, cannot be edited or sits in the trash is no place for one. With no single fit there is no guess:
     * the passkey gets an entry of its own.
     */
    fun entryFor(passkey: Passkey, entries: List<Password>): Password? {
        if (passkey.userName.isBlank()) return null
        return candidates(passkey, entries).singleOrNull { it.username.equals(passkey.userName, ignoreCase = true) }
    }

    /**
     * Every entry [passkey] could be put on: those for its site that can be edited and have no passkey yet.
     *
     * Wider than [entryFor] on purpose. This is the list a person chooses from, and the account's name on the site
     * need not be the user name its entry was saved under: one may be an email address and the other a handle.
     */
    fun candidates(passkey: Passkey, entries: List<Password>): List<Password> =
        entries.filter { entry ->
            entry.editable &&
                !entry.trashed &&
                servesSite(entry.url, passkey.rpId) &&
                read(entry.customFields) == null
        }

    /** Whether an entry with [url] is for the site a passkey of [rpId] signs in to. */
    fun servesSite(url: String, rpId: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == rpId || host.endsWith(".$rpId") || Domains.sameSite(host, rpId)
    }

    private fun hostOf(url: String): String? {
        val trimmed = url.trim().ifEmpty { return null }
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        return Domains.normalizeHost(runCatching { URI(withScheme).host }.getOrNull())
    }
}
