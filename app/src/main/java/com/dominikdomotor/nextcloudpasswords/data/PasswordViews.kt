package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password

/**
 * What each [PasswordView] holds, and which of them the list offers.
 *
 * Everything is read off the password as the server reports it, so a view costs no request of its own and is right
 * for as long as the list is. Kept free of Android types so it can be unit tested.
 */
object PasswordViews {
    /** The views that can be switched off. [PasswordView.ALL] cannot: it is the list. */
    val OPTIONAL: List<PasswordView> = PasswordView.entries - PasswordView.ALL

    /**
     * Raised whenever a view is added, with the new view listed under the number it replaced.
     *
     * The chosen views are stored as a list, so a view added later is in nobody's list and would stay switched off
     * for everyone who installed the app before it existed, with nothing to tell them it is there. Each round is
     * therefore switched on once for an existing choice. Switched off again afterwards, it stays off.
     */
    const val REVISION = 1

    private val ADDED_SINCE = mapOf(0 to listOf(PasswordView.PASSKEYS))

    /** [chosen] with the views that arrived since [revision] switched on. */
    fun addedSince(revision: Int, chosen: List<PasswordView?>): List<PasswordView> {
        val arrived = (revision until REVISION).flatMap { ADDED_SINCE[it].orEmpty() }
        return OPTIONAL.filter { it in chosen || it in arrived }
    }

    /** The server's ratings for a password that is outdated or a duplicate, and for one that is known to be broken. */
    private const val STATUS_WEAKENED = 1
    private const val STATUS_INSECURE = 2

    /**
     * [trash] is its own list: a trashed password is in none of the others. [tag] narrows the tagged ones to one tag;
     * without it the view holds every password that has any.
     */
    fun filter(
        passwords: List<Password>,
        view: PasswordView,
        trash: List<Password> = emptyList(),
        tag: String? = null,
    ): List<Password> =
        when (view) {
            PasswordView.ALL -> passwords
            PasswordView.FAVORITES -> passwords.filter { it.favorite }
            // The id of the share a password arrived through; only somebody else's password has one.
            PasswordView.SHARED_WITH_ME -> passwords.filter { !it.share.isNullOrBlank() }
            PasswordView.SHARED_BY_ME -> passwords.filter { it.shared }
            // One still waiting to be uploaded has not been rated, and not rated is not the same as weak.
            PasswordView.WEAK -> passwords.filter { it.status == STATUS_WEAKENED || it.status == STATUS_INSECURE }
            PasswordView.TAGS -> passwords.filter { if (tag == null) it.tags.isNotEmpty() else tag in it.tags }
            // Read off the entry like the rest: a passkey is a hidden field of the entry for its site.
            PasswordView.PASSKEYS -> passwords.filter { PasskeyFields.read(it.customFields) != null }
            PasswordView.TRASH -> trash
        }

    /**
     * The views to offer, in the order they appear: everything first, then the chosen ones in their own fixed order.
     *
     * Takes what was stored rather than trusting it. A list written by a later version can name a view this one does
     * not have, which arrives as null, and a hand-edited one can name a view twice.
     */
    fun offered(chosen: List<PasswordView?>): List<PasswordView> =
        listOf(PasswordView.ALL) + OPTIONAL.filter { it in chosen }

    /** The view the list opens on: the one it was left on, where that is what was asked for, else the chosen one. */
    fun start(settings: Settings): PasswordView =
        if (settings.rememberPasswordView) settings.lastPasswordView else settings.defaultPasswordView

    /** The view to show: the one picked by hand while it is still offered, else the one to start on, else all. */
    fun showing(offered: List<PasswordView>, picked: PasswordView?, start: PasswordView?): PasswordView =
        picked?.takeIf { it in offered } ?: start?.takeIf { it in offered } ?: PasswordView.ALL
}
