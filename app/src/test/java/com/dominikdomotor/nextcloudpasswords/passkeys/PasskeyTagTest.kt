package com.dominikdomotor.nextcloudpasswords.passkeys

import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasskeyTagTest {
    private val fields = PasskeyFields.write("", Passkey(id = "aWQ", rpId = "example.org", privateKey = "a2V5"))!!

    @Test
    fun `the tag is found by its name, however it is written`() {
        val tags = listOf(Tag(id = "a", label = "Work"), Tag(id = "b", label = " passkey "))
        assertEquals("b", PasskeyTag.find(tags)?.id)
        assertNull(PasskeyTag.find(tags.take(1)))
    }

    @Test
    fun `only entries with a passkey and without the tag are missing it`() {
        val untagged = Password(id = "1", customFields = fields, editable = true)
        val tagged = Password(id = "2", customFields = fields, tags = listOf("t"), editable = true)
        val plain = Password(id = "3", editable = true)
        assertEquals(listOf(untagged), PasskeyTag.missingOn(listOf(untagged, tagged, plain), "t"))
        assertEquals(listOf(untagged, tagged), PasskeyTag.missingOn(listOf(untagged, tagged, plain), null))
    }

    @Test
    fun `the tag is taken off the entries that carry it and can be changed`() {
        val tagged = Password(id = "1", customFields = fields, tags = listOf("t", "u"), editable = true)
        val byHand = Password(id = "2", tags = listOf("t"), editable = true)
        val other = Password(id = "3", tags = listOf("u"), editable = true)
        val readOnly = Password(id = "4", tags = listOf("t"), editable = false)
        assertEquals(listOf(tagged, byHand), PasskeyTag.carriedBy(listOf(tagged, byHand, other, readOnly), "t"))
    }

    @Test
    fun `an entry that cannot be changed on the server is left alone`() {
        val readOnly = Password(id = "1", customFields = fields, editable = false)
        val trashed = Password(id = "2", customFields = fields, trashed = true, editable = true)
        val waiting = Password(id = PendingPasswordStore.PENDING_ID_PREFIX + "x", customFields = fields, editable = true)
        assertEquals(emptyList<Password>(), PasskeyTag.missingOn(listOf(readOnly, trashed, waiting), "t"))
    }
}
