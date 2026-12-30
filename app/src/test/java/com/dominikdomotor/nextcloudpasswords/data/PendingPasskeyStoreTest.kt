package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.passkeys.Passkey
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingPasskeyStoreTest {
    private val passkey = Passkey(id = "Y3JlZGVudGlhbA", rpId = "example.org", privateKey = "a2V5")
    private val text = CustomFields.serialize(listOf(CustomField("Card PIN", CustomFields.TYPE_TEXT, "1234")))

    @Test
    fun `a waiting passkey is on its entry and on no other`() {
        val mine = Password(id = "a", customFields = text)
        val other = Password(id = "b")
        val (first, second) = PendingPasskeyStore.overlay(listOf(mine, other), listOf(WaitingPasskey(passkey, "a")))
        assertEquals(passkey, PasskeyFields.read(first.customFields))
        assertEquals(2, CustomFields.parse(first.customFields)!!.size)
        assertEquals(other, second)
    }

    @Test
    fun `a waiting passkey takes the place of the one its entry had`() {
        val entry = Password(id = "a", customFields = PasskeyFields.write("", passkey.copy(id = "ZGVhZA"))!!)
        val shown = PendingPasskeyStore.overlay(listOf(entry), listOf(WaitingPasskey(passkey, "a"))).single()
        assertEquals(passkey.id, PasskeyFields.read(shown.customFields)!!.id)
    }

    @Test
    fun `an entry whose fields cannot be read is left as it is`() {
        val entry = Password(id = "a", customFields = "not json")
        assertEquals(listOf(entry), PendingPasskeyStore.overlay(listOf(entry), listOf(WaitingPasskey(passkey, "a"))))
        assertNull(PasskeyFields.read(entry.customFields))
    }

    @Test
    fun `a passkey of its own gets an entry for its site with a password`() {
        val entry = PasskeyFields.newEntry(passkey.copy(rpName = "Example", userName = "erin"), "generated")
        assertEquals("Example", entry.label)
        assertEquals("erin", entry.username)
        assertEquals("https://example.org", entry.url)
        assertEquals("generated", entry.password)
        assertEquals(passkey.id, PasskeyFields.read(entry.customFields)!!.id)
    }
}
