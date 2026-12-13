package com.dominikdomotor.nextcloudpasswords.managers.network

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertEquals
import org.junit.Test

class FaviconSubjectTest {
    @Test
    fun `a site's domain is asked for as it is`() {
        assertEquals("example.org", faviconSubject("example.org", Password(label = "Anything")))
    }

    @Test
    fun `without a site the label is asked for, made safe for an address`() {
        assertEquals("My%20bank%2Fcard%3F", faviconSubject(null, Password(label = "My bank/card?")))
    }

    @Test
    fun `the label of an entry encrypted end to end never leaves the device`() {
        assertEquals("default", faviconSubject(null, Password(label = "Secret name", cseType = "CSEv1r1")))
    }

    @Test
    fun `an entry with neither site nor label gets the default icon`() {
        assertEquals("default", faviconSubject(null, Password()))
    }
}
