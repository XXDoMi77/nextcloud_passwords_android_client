package com.dominikdomotor.nextcloudpasswords.fragments.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageDialogTest {
    @Test
    fun `no choice means following the system`() {
        assertNull(LanguageDialog.chosenAmong(""))
    }

    @Test
    fun `a choice is recognised with and without a region`() {
        assertEquals("de", LanguageDialog.chosenAmong("de")?.tag)
        assertEquals("de", LanguageDialog.chosenAmong("de-AT")?.tag)
        assertEquals("en", LanguageDialog.chosenAmong("en-GB,de-DE")?.tag)
    }

    @Test
    fun `a language the app is not translated into is no choice`() {
        assertNull(LanguageDialog.chosenAmong("fr-FR"))
    }
}
