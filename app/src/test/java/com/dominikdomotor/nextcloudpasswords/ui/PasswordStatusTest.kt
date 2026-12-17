package com.dominikdomotor.nextcloudpasswords.ui

import com.dominikdomotor.nextcloudpasswords.R
import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordStatusTest {
    @Test
    fun `a weakened password says which way it is weakened`() {
        assertEquals(R.string.password_status_duplicate, PasswordStatus.explanationFor(1, "DUPLICATE"))
        assertEquals(R.string.password_status_outdated, PasswordStatus.explanationFor(1, "OUTDATED"))
    }

    @Test
    fun `a breached password says so`() {
        assertEquals(R.string.password_status_breached, PasswordStatus.explanationFor(2, "BREACHED"))
    }

    @Test
    fun `a code the app does not know falls back to the rating`() {
        assertEquals(R.string.the_password_is_secure, PasswordStatus.explanationFor(0, "GOOD"))
        assertEquals(R.string.the_password_is_insecure, PasswordStatus.explanationFor(2, ""))
        assertEquals(
            R.string.the_password_is_either_outdated_or_a_duplicate,
            PasswordStatus.explanationFor(1, "SOMETHING_NEW"),
        )
    }
}
