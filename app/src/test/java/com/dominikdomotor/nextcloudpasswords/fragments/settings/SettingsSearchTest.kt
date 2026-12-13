package com.dominikdomotor.nextcloudpasswords.fragments.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private fun found(text: String, query: String) = SettingsSearch.matches(text, SettingsSearch.wordsOf(query))

    @Test
    fun aWordMatchesAnywhereAndInAnyCase() {
        assertTrue(found("Hide passwords Open a password's details with the password masked", "MASK"))
        assertFalse(found("Hide passwords", "clipboard"))
    }

    @Test
    fun everyWordHasToMatchButInAnyOrder() {
        assertTrue(found("Clear clipboard after copying a password", "password clear"))
        assertFalse(found("Clear clipboard after copying a password", "password theme"))
    }

    @Test
    fun accentsDoNotGetInTheWay() {
        assertTrue(found("Automatisch ausfüllen", "ausfullen"))
        assertTrue(found("Passwortlänge", "LÄNGE"))
    }

    @Test
    fun aBlankQueryHasNoWords() {
        assertEquals(emptyList<String>(), SettingsSearch.wordsOf("   "))
    }
}
