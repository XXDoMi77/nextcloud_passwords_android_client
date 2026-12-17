package com.dominikdomotor.nextcloudpasswords.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomFieldsTest {
    private val text = CustomField("PIN", CustomFields.TYPE_TEXT, "1234")
    private val secret = CustomField("Recovery", CustomFields.TYPE_SECRET, "s3cr3t")
    private val otp = CustomField("client.ios.otp", "data", "{\"secret\":\"ABC\"}")

    @Test
    fun `no fields is written as nothing or as an empty list`() {
        assertEquals(emptyList<CustomField>(), CustomFields.parse(""))
        assertEquals(emptyList<CustomField>(), CustomFields.parse("[]"))
        assertEquals(emptyList<CustomField>(), CustomFields.parse("null"))
    }

    @Test
    fun `a list survives being written and read back`() {
        val fields = listOf(text, secret, otp)
        assertEquals(fields, CustomFields.parse(CustomFields.serialize(fields)))
    }

    @Test
    fun `the first API version's object shape is read too`() {
        val raw = "{\"PIN\":{\"type\":\"text\",\"value\":\"1234\"}}"
        assertEquals(listOf(text), CustomFields.parse(raw))
    }

    @Test
    fun `what cannot be understood is not turned into no fields`() {
        assertNull(CustomFields.parse("not json"))
        assertNull(CustomFields.parse("[1, 2]"))
        assertNull(CustomFields.parse("[{\"type\":\"text\"}]"))
        assertNull(CustomFields.parse("42"))
    }

    @Test
    fun `quotes and line breaks in a value survive`() {
        val awkward = CustomField("Note \"x\"", CustomFields.TYPE_TEXT, "line one\nline \\ two")
        assertEquals(listOf(awkward), CustomFields.parse(CustomFields.serialize(listOf(awkward))))
    }

    @Test
    fun `another client's field stays in its place through an edit`() {
        val changed = text.copy(value = "9999")
        assertEquals(
            listOf(changed, otp, secret),
            CustomFields.merge(listOf(text, otp, secret), mapOf(0 to changed, 2 to secret), emptyList()),
        )
    }

    @Test
    fun `removing a field leaves the others in their order`() {
        assertEquals(listOf(otp, secret), CustomFields.merge(listOf(text, otp, secret), mapOf(2 to secret), emptyList()))
    }

    @Test
    fun `removing every visible field keeps the hidden one`() {
        assertEquals(listOf(otp), CustomFields.merge(listOf(text, otp, secret), emptyMap(), emptyList()))
    }

    @Test
    fun `a new field goes to the end`() {
        val added = CustomField("Mail", CustomFields.TYPE_EMAIL, "a@b.c")
        assertEquals(listOf(text, otp, added), CustomFields.merge(listOf(text, otp), mapOf(0 to text), listOf(added)))
    }

    @Test
    fun `only four types are the app's to edit`() {
        assertEquals(listOf(true, true, false), listOf(text, secret, otp).map { it.isVisible })
        assertEquals(false, CustomField("Scan", "file", "/Documents/a.pdf").isVisible)
    }
}
