package com.dominikdomotor.nextcloudpasswords.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DonationTest {
    @Test
    fun `the two return pages are recognised in both forms`() {
        assertEquals(Donation.Outcome.THANKS, Donation.outcomeOf("https", Donation.HOST, "/donate/thanks"))
        assertEquals(Donation.Outcome.CANCELLED, Donation.outcomeOf("https", Donation.HOST, "/donate/cancelled/"))
        assertEquals(Donation.Outcome.THANKS, Donation.outcomeOf("npac", "donate", "/thanks"))
        assertEquals(Donation.Outcome.CANCELLED, Donation.outcomeOf("npac", "donate", "/cancelled"))
    }

    @Test
    fun `the donation page itself and anything else is not a return`() {
        assertNull(Donation.outcomeOf("https", Donation.HOST, "/donate"))
        assertNull(Donation.outcomeOf("https", Donation.HOST, "/thanks"))
        assertNull(Donation.outcomeOf("https", "example.org", "/donate/thanks"))
        assertNull(Donation.outcomeOf("http", Donation.HOST, "/donate/thanks"))
        assertNull(Donation.outcomeOf("npac", "other", "/thanks"))
        assertNull(Donation.outcomeOf(null, null, null))
    }
}
