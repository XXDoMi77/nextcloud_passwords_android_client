package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.data.CustomField
import com.dominikdomotor.nextcloudpasswords.data.CustomFields
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasskeyFieldsTest {
    private val passkey =
        Passkey(
            id = "Y3JlZGVudGlhbA",
            rpId = "example.org",
            rpName = "Example",
            userHandle = "dXNlcg",
            userName = "erin",
            userDisplayName = "Erin",
            privateKey = "a2V5",
            created = 1_800_000_000_000,
        )
    private val text = CustomField("Card PIN", CustomFields.TYPE_TEXT, "1234")
    private val otp = CustomField("client.ios.otp", "data", "{\"secret\":\"JBSWY3DP\"}")

    private fun entry(url: String, username: String, fields: String = "", editable: Boolean = true) =
        Password(id = url + username, url = url, username = username, customFields = fields, editable = editable)

    @Test
    fun `a passkey written is the passkey read`() {
        val fields = PasskeyFields.write("", passkey)!!
        assertEquals(passkey, PasskeyFields.read(fields))
    }

    @Test
    fun `writing leaves every other field as and where it was`() {
        val before = CustomFields.serialize(listOf(text, otp))
        val after = CustomFields.parse(PasskeyFields.write(before, passkey)!!)!!
        assertEquals(listOf(text, otp), after.take(2))
        assertEquals(PasskeyFields.LABEL, after[2].label)
        assertEquals("data", after[2].type)
    }

    @Test
    fun `a second write replaces the first, and removing leaves the rest`() {
        val once = PasskeyFields.write(CustomFields.serialize(listOf(text)), passkey)!!
        val twice = PasskeyFields.write(once, passkey.copy(id = "bmV3"))!!
        assertEquals(2, CustomFields.parse(twice)!!.size)
        assertEquals("bmV3", PasskeyFields.read(twice)!!.id)
        val removed = PasskeyFields.write(twice, null)!!
        assertEquals(listOf(text), CustomFields.parse(removed))
        assertNull(PasskeyFields.read(removed))
    }

    @Test
    fun `fields that cannot be read are not written over`() {
        assertNull(PasskeyFields.write("not json", passkey))
        assertNull(PasskeyFields.read("not json"))
    }

    @Test
    fun `a visible field that happens to carry the name is not a passkey`() {
        val fields = CustomFields.serialize(listOf(CustomField(PasskeyFields.LABEL, CustomFields.TYPE_TEXT, "hello")))
        assertNull(PasskeyFields.read(fields))
    }

    @Test
    fun `a record without a key is not a passkey`() {
        val fields = CustomFields.serialize(listOf(CustomField(PasskeyFields.LABEL, "data", "{\"id\":\"a\"}")))
        assertNull(PasskeyFields.read(fields))
    }

    @Test
    fun `the entry for the same site and account takes the passkey`() {
        val entries = listOf(entry("https://www.example.org/login", "Erin"), entry("https://other.net", "erin"))
        assertEquals(entries[0], PasskeyFields.entryFor(passkey, entries))
    }

    @Test
    fun `another account on the site does not`() {
        assertNull(PasskeyFields.entryFor(passkey, listOf(entry("https://example.org", "frank"))))
    }

    @Test
    fun `two entries that both fit are no single answer`() {
        val entries = listOf(entry("https://example.org", "erin"), entry("https://login.example.org", "erin"))
        assertNull(PasskeyFields.entryFor(passkey, entries))
    }

    @Test
    fun `an entry that has a passkey, or cannot be edited, is passed over`() {
        val taken = entry("https://example.org", "erin", PasskeyFields.write("", passkey.copy(id = "b2xk"))!!)
        val readOnly = entry("https://example.org", "erin", editable = false)
        assertNull(PasskeyFields.entryFor(passkey, listOf(taken, readOnly)))
        val free = entry("https://example.org/", "erin")
        assertEquals(free, PasskeyFields.entryFor(passkey, listOf(taken, readOnly, free)))
    }

    @Test
    fun `an entry whose passkey for the account the site does not know of can be replaced`() {
        val account = passkey.copy(userHandle = "dXNlcg")
        val dead = entry("https://example.org", "erin", PasskeyFields.write("", account.copy(id = "ZGVhZA"))!!)
        val known = entry("https://example.org", "erin", PasskeyFields.write("", account.copy(id = "a25vd24"))!!)
        val otherAccount =
            entry("https://example.org", "frank", PasskeyFields.write("", account.copy(id = "b3RoZXI", userHandle = "b3RoZXI"))!!)
        assertEquals(
            listOf(dead),
            PasskeyFields.replaceable(account, known = listOf("a25vd24"), entries = listOf(dead, known, otherAccount)),
        )
    }

    @Test
    fun `the entries to choose from are the site's, whatever their user name`() {
        val mine = entry("https://example.org", "erin")
        val other = entry("https://example.org", "erin@example.org")
        val taken = entry("https://example.org", "frank", PasskeyFields.write("", passkey.copy(id = "b2xk"))!!)
        val elsewhere = entry("https://other.net", "erin")
        assertEquals(listOf(mine, other), PasskeyFields.candidates(passkey, listOf(mine, other, taken, elsewhere)))
    }

    @Test
    fun `a site is matched by host, with or without a scheme`() {
        assertTrue(PasskeyFields.servesSite("example.org", "example.org"))
        assertTrue(PasskeyFields.servesSite("https://accounts.example.org/x", "example.org"))
        assertTrue(!PasskeyFields.servesSite("https://example.org.evil.net", "example.org"))
        assertTrue(!PasskeyFields.servesSite("", "example.org"))
    }
}
