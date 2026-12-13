package com.dominikdomotor.nextcloudpasswords.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordUrlsTest {
    @Test
    fun aPrefixLeftOnItsOwnIsNoAddress() {
        assertEquals("", PasswordUrls.normalize("https://"))
        assertEquals("", PasswordUrls.normalize("  "))
    }

    @Test
    fun anAddressWithoutASchemeGetsHttps() {
        assertEquals("https://example.com/login", PasswordUrls.normalize(" example.com/login "))
    }

    @Test
    fun anAddressWithASchemeIsKept() {
        assertEquals("http://10.0.2.2:8080", PasswordUrls.normalize("http://10.0.2.2:8080"))
        assertEquals("androidapp://com.example.app", PasswordUrls.normalize("androidapp://com.example.app"))
    }

    @Test
    fun anAppAddressNamesItsPackage() {
        assertEquals("com.example.app", PasswordUrls.appPackage(PasswordUrls.forApp("com.example.app")))
        assertNull(PasswordUrls.appPackage("https://example.com"))
        assertNull(PasswordUrls.appPackage("androidapp://"))
    }

    @Test
    fun webAndAppAddressesAreValidAndNonsenseIsNot() {
        assertTrue(PasswordUrls.isValid(""))
        assertTrue(PasswordUrls.isValid("https://example.com"))
        assertTrue(PasswordUrls.isValid("androidapp://com.example.app"))
        assertFalse(PasswordUrls.isValid("https://two words"))
        assertFalse(PasswordUrls.isValid("ftp://example.com"))
    }
}
