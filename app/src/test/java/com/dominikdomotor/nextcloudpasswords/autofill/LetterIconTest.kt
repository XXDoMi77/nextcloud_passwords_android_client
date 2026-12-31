package com.dominikdomotor.nextcloudpasswords.autofill

import org.junit.Assert.assertEquals
import org.junit.Test

class LetterIconTest {
    @Test
    fun `the letter is the first of the site's domain, or of the entry's name without one`() {
        assertEquals("e", LetterIcon.letterFor("https://www.example.com/login?x=1", "My bank"))
        assertEquals("1", LetterIcon.letterFor("https://10.0.2.2:8443", "Local Nextcloud"))
        assertEquals("M", LetterIcon.letterFor("", "My bank"))
        assertEquals("M", LetterIcon.letterFor("not an address", " My bank"))
        assertEquals("?", LetterIcon.letterFor("", ""))
    }

    /** The steps are what the server's own code gives for these letters; the colours follow from the steps. */
    @Test
    fun `the colour is the one the server picks for the same letter`() {
        assertEquals(0xb6469d, LetterIcon.color("1")) // step 0
        assertEquals(0xb6469d, LetterIcon.color("b")) // step 0
        assertEquals(0x0082c9, LetterIcon.color("L")) // step 12
        assertEquals(LetterIcon.color("l"), LetterIcon.color("L"))
    }

    @Test
    fun `the letter stands on a tenth of its colour over white`() {
        assertEquals(0xe5f2f9, LetterIcon.background(0x0082c9))
    }
}
