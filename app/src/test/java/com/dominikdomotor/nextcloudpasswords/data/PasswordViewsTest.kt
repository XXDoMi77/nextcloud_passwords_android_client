package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.passkeys.Passkey
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordViewsTest {
    private val plain = Password(id = "plain", label = "Plain")
    private val starred = Password(id = "starred", label = "Starred", favorite = true)
    private val received = Password(id = "received", label = "Received", share = "share-id")
    private val handedOut = Password(id = "handed-out", label = "Handed out", shared = true)
    private val outdated = Password(id = "outdated", label = "Outdated", status = 1)
    private val broken = Password(id = "broken", label = "Broken", status = 2, favorite = true)
    private val unrated = Password(id = "unrated", label = "Unrated", status = 3)
    private val waiting = Password(id = "waiting", label = "Waiting", status = PendingPasswordStore.PENDING_STATUS)
    private val all = listOf(plain, starred, received, handedOut, outdated, broken, unrated, waiting)

    private fun ids(view: PasswordView) = PasswordViews.filter(all, view).map { it.id }

    @Test
    fun `all is the list untouched`() {
        assertEquals(all, PasswordViews.filter(all, PasswordView.ALL))
    }

    @Test
    fun `favourites are the starred ones, in the order they came`() {
        assertEquals(listOf("starred", "broken"), ids(PasswordView.FAVORITES))
    }

    @Test
    fun `shared with me is what arrived through a share`() {
        assertEquals(listOf("received"), ids(PasswordView.SHARED_WITH_ME))
        val blank = Password(id = "blank", share = "")
        assertEquals(emptyList<Password>(), PasswordViews.filter(listOf(blank), PasswordView.SHARED_WITH_ME))
    }

    @Test
    fun `shared by me is what this account handed out`() {
        assertEquals(listOf("handed-out"), ids(PasswordView.SHARED_BY_ME))
    }

    @Test
    fun `weak is outdated or broken, and neither unrated nor still waiting for upload`() {
        assertEquals(listOf("outdated", "broken"), ids(PasswordView.WEAK))
    }

    @Test
    fun `all is always offered and comes first, the rest keep their own order`() {
        assertEquals(
            listOf(PasswordView.ALL, PasswordView.FAVORITES, PasswordView.WEAK),
            PasswordViews.offered(listOf(PasswordView.WEAK, PasswordView.FAVORITES)),
        )
        assertEquals(listOf(PasswordView.ALL), PasswordViews.offered(emptyList()))
    }

    @Test
    fun `a stored list with an unknown or repeated view is taken for what it does hold`() {
        assertEquals(
            listOf(PasswordView.ALL, PasswordView.WEAK),
            PasswordViews.offered(listOf(null, PasswordView.WEAK, PasswordView.WEAK, PasswordView.ALL)),
        )
    }

    @Test
    fun `a new install offers every view and starts on all`() {
        val settings = Settings()
        assertEquals(PasswordView.entries.toList(), PasswordViews.offered(settings.passwordViews))
        assertEquals(PasswordView.ALL, settings.defaultPasswordView)
    }

    @Test
    fun `the list opens on the chosen view, or on the one it was left on when that was asked for`() {
        val settings = Settings(defaultPasswordView = PasswordView.FAVORITES, lastPasswordView = PasswordView.WEAK)
        assertEquals(PasswordView.FAVORITES, PasswordViews.start(settings))
        assertEquals(PasswordView.WEAK, PasswordViews.start(settings.copy(rememberPasswordView = true)))
    }

    @Test
    fun `the view picked by hand wins over the one to start on`() {
        val offered = PasswordViews.offered(PasswordViews.OPTIONAL)
        assertEquals(PasswordView.WEAK, PasswordViews.showing(offered, PasswordView.WEAK, PasswordView.FAVORITES))
        assertEquals(PasswordView.FAVORITES, PasswordViews.showing(offered, null, PasswordView.FAVORITES))
    }

    @Test
    fun `a view that is no longer offered falls back, in the end to all`() {
        val offered = PasswordViews.offered(listOf(PasswordView.FAVORITES))
        assertEquals(PasswordView.FAVORITES, PasswordViews.showing(offered, PasswordView.WEAK, PasswordView.FAVORITES))
        assertEquals(PasswordView.ALL, PasswordViews.showing(offered, PasswordView.WEAK, PasswordView.WEAK))
        assertEquals(PasswordView.ALL, PasswordViews.showing(offered, null, null))
    }

    @Test
    fun `tags hold every tagged password, or only those with the picked tag`() {
        val one = Password(id = "one", tags = listOf("red"))
        val two = Password(id = "two", tags = listOf("red", "blue"))
        val tagged = listOf(plain, one, two)
        assertEquals(listOf(one, two), PasswordViews.filter(tagged, PasswordView.TAGS))
        assertEquals(listOf(two), PasswordViews.filter(tagged, PasswordView.TAGS, tag = "blue"))
        assertEquals(emptyList<Password>(), PasswordViews.filter(tagged, PasswordView.TAGS, tag = "gone"))
    }

    @Test
    fun `a view added later is switched on once for a choice made before it`() {
        val before = listOf(PasswordView.FAVORITES, PasswordView.TRASH)
        assertEquals(
            listOf(PasswordView.FAVORITES, PasswordView.PASSKEYS, PasswordView.TRASH),
            PasswordViews.addedSince(0, before),
        )
        assertEquals(before, PasswordViews.addedSince(PasswordViews.REVISION, before))
    }

    @Test
    fun `the passkeys view holds the entries that carry one`() {
        val passkey = Passkey(id = "aWQ", rpId = "example.org", privateKey = "a2V5")
        val with = Password(id = "with", customFields = PasskeyFields.write("", passkey)!!)
        val without = Password(id = "without", customFields = "[{\"label\":\"PIN\",\"type\":\"text\",\"value\":\"1\"}]")
        assertEquals(listOf(with), PasswordViews.filter(listOf(with, without), PasswordView.PASSKEYS))
    }

    @Test
    fun `the trash is its own list and nothing from the others`() {
        val binned = listOf(Password(id = "binned", trashed = true))
        assertEquals(binned, PasswordViews.filter(all, PasswordView.TRASH, trash = binned))
        assertEquals(emptyList<Password>(), PasswordViews.filter(all, PasswordView.TRASH))
        assertEquals(all, PasswordViews.filter(all, PasswordView.ALL, trash = binned))
    }
}
