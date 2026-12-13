package com.dominikdomotor.nextcloudpasswords.managers

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which passwords an account with end-to-end encryption sends unencrypted all the same. */
class EncryptionRuleTest {
    @Test
    fun `a new password is encrypted`() {
        assertFalse(staysUnencrypted(Password(label = "New")))
    }

    @Test
    fun `an encrypted password stays encrypted when it is edited`() {
        assertFalse(staysUnencrypted(Password(id = "a", cseType = "CSEv1r1")))
    }

    @Test
    fun `a password shared with others is not encrypted, or the server refuses the edit`() {
        assertTrue(staysUnencrypted(Password(id = "a", cseType = "CSEv1r1", shared = true)))
    }

    @Test
    fun `a password received through a share is not encrypted`() {
        assertTrue(staysUnencrypted(Password(id = "a", share = "share-id")))
        assertFalse(staysUnencrypted(Password(id = "a", cseType = "CSEv1r1", share = "")))
    }

    @Test
    fun `a password that exists unencrypted is left that way`() {
        assertTrue(staysUnencrypted(Password(id = "a", cseType = "none")))
    }
}
