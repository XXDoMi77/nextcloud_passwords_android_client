package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSyncTest {
    private fun changed() =
        Settings(
            passwordLength = 31,
            showCounts = false,
            themeMode = ThemeMode.AMOLED,
            passwordViews = listOf(PasswordView.FAVORITES),
            autofillUsernameWords = listOf("benutzer", "größe"),
            accentColorOverride = "#112233",
            autofillBlockedApps = listOf("org.example.bank"),
        )

    @Test
    fun `nothing secret or bound to one device is shared`() {
        val shared = SettingsSync.snapshot(Settings(token = "t", e2ePassphrase = "p", appLockHash = "h", server = "s"))
        assertEquals(SettingsSync.KEYS.toSet(), shared.keySet())
        listOf("token", "basicAuth", "e2ePassphrase", "appLockHash", "appLockSalt", "server", "username").forEach {
            assertFalse(it, shared.has(it))
        }
    }

    @Test
    fun `the settings survive the trip through the store, in pieces that fit it`() {
        val values = SettingsSync.snapshot(changed())
        val stored = SettingsSync.encode(values)
        assertTrue(stored.all { (name, value) -> name.length <= 48 && value.length <= 128 })
        assertTrue(stored.size > 2)
        assertEquals(SettingsSync.Stored.Values(values), SettingsSync.decode(stored))
    }

    @Test
    fun `an empty store and a half written one are told apart`() {
        assertEquals(SettingsSync.Stored.Nothing, SettingsSync.decode(emptyMap()))
        val stored = SettingsSync.encode(SettingsSync.snapshot(changed()))
        assertEquals(SettingsSync.Stored.Unreadable, SettingsSync.decode(stored - "${SettingsSync.HEADER}.0"))
        assertEquals(SettingsSync.Stored.Unreadable, SettingsSync.decode(mapOf(SettingsSync.HEADER to "9:1")))
    }

    @Test
    fun `applying a snapshot makes the settings equal to its source`() {
        val target = Settings(token = "kept")
        SettingsSync.applyTo(target, SettingsSync.snapshot(changed()))
        assertEquals(SettingsSync.snapshot(changed()), SettingsSync.snapshot(target))
        assertEquals("kept", target.token)
    }

    @Test
    fun `a value this version cannot read is left as it was`() {
        val values = SettingsSync.snapshot(changed())
        values.add("themeMode", JsonPrimitive("SEPIA"))
        val target = Settings(themeMode = ThemeMode.LIGHT)
        SettingsSync.applyTo(target, values)
        assertEquals(ThemeMode.LIGHT, target.themeMode)
        assertEquals(31, target.passwordLength)
    }

    @Test
    fun `an account without stored settings gets this device's`() {
        val local = SettingsSync.snapshot(changed())
        assertEquals(SettingsSync.Step.Push(local), SettingsSync.plan(null, local, null))
    }

    @Test
    fun `a new installation takes the stored settings without asking`() {
        val remote = SettingsSync.snapshot(changed())
        val step = SettingsSync.plan(null, SettingsSync.snapshot(Settings()), remote)
        assertEquals(SettingsSync.Step.Apply(remote, push = false), step)
    }

    @Test
    fun `a device with settings of its own asks before either side is overwritten`() {
        val local = SettingsSync.snapshot(Settings(passwordLength = 12))
        assertEquals(SettingsSync.Step.Ask, SettingsSync.plan(null, local, SettingsSync.snapshot(changed())))
        assertEquals(SettingsSync.Step.Keep(local), SettingsSync.plan(null, local, local))
    }

    @Test
    fun `the settings two sides differ on are named, and counters are not among them`() {
        val local = SettingsSync.snapshot(Settings(passwordLength = 12, passwordViewsRevision = 1))
        val remote = SettingsSync.snapshot(Settings(showCounts = false, passwordViewsRevision = 5))
        assertEquals(listOf("passwordLength", "showCounts"), SettingsSync.differing(local, remote))
    }

    @Test
    fun `changes made on two devices are both kept`() {
        val base = SettingsSync.snapshot(Settings())
        val local = SettingsSync.snapshot(Settings(passwordLength = 40))
        val remote = SettingsSync.snapshot(Settings(showCounts = false))
        val step = SettingsSync.plan(base, local, remote) as SettingsSync.Step.Apply
        assertTrue(step.push)
        assertEquals(SettingsSync.snapshot(Settings(passwordLength = 40, showCounts = false)), step.values)
    }

    @Test
    fun `a change from elsewhere is taken and one made here is sent`() {
        val base = SettingsSync.snapshot(Settings())
        val other = SettingsSync.snapshot(Settings(showCounts = false))
        assertEquals(SettingsSync.Step.Apply(other, push = false), SettingsSync.plan(base, base, other))
        assertEquals(SettingsSync.Step.Apply(other, push = true), SettingsSync.plan(base, other, base))
        assertEquals(SettingsSync.Step.Keep(base), SettingsSync.plan(base, base, base))
    }

    @Test
    fun `a setting changed while its upload was on the way is not put back`() {
        val base = SettingsSync.snapshot(Settings())
        val compared = SettingsSync.snapshot(Settings(showCounts = false))
        val remote = SettingsSync.snapshot(Settings(passwordLength = 40))
        val step = SettingsSync.plan(base, compared, remote) as SettingsSync.Step.Apply

        // Changed by the user after the comparison, before the answer came back.
        val now = Settings(showCounts = true, hidePasswords = false)
        SettingsSync.applyTo(now, SettingsSync.incoming(compared, step.values))

        assertEquals(40, now.passwordLength)
        assertTrue(now.showCounts)
        assertFalse(now.hidePasswords)
    }

    @Test
    fun `a setting only a newer version knows is carried along`() {
        val base = SettingsSync.snapshot(Settings())
        val remote = SettingsSync.snapshot(Settings()).apply { add("fromTheFuture", JsonPrimitive(7)) }
        val local = SettingsSync.snapshot(Settings(passwordLength = 40))
        val step = SettingsSync.plan(base, local, remote) as SettingsSync.Step.Apply
        assertEquals(7, step.values.get("fromTheFuture").asInt)
        assertEquals(40, step.values.get("passwordLength").asInt)
        assertNull(SettingsSync.parse(""))
    }
}
