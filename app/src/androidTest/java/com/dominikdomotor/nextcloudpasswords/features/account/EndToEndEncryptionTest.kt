package com.dominikdomotor.nextcloudpasswords.features.account

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.Account
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.managers.CseCryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Signs in to an account with end-to-end encryption, unlocks it, and takes a password through it.
 *
 * The account has to ask for its passphrase before it shows anything. A password created there has to come back
 * from the server marked as encrypted and still read as what was typed, and its details must not offer sharing,
 * which the server cannot do for encrypted entries.
 *
 * Needs `e2eUser`, `e2ePassword` and `e2ePassphrase` for the encrypted account, and `user` and `password` for the
 * account the app is signed in to, which it returns to at the end. A failed run can leave it on the encrypted
 * account, or signed out.
 */
@RunWith(AndroidJUnit4::class)
class EndToEndEncryptionTest {
    @Test
    fun anEncryptedAccountUnlocksAndStoresAPassword() {
        val names = listOf("user", "password", "e2eUser", "e2ePassword", "e2ePassphrase")
        val (user, password, e2eUser, e2ePassword) = names.map { FeatureRun.argument(it).orEmpty() }
        assumeTrue("Needs ${names.joinToString()}.", names.none { FeatureRun.argument(it).isNullOrBlank() })

        var server = ""
        FeatureRun.on("e2e-1-sign-out") {
            server = storage.settings.value.server
            Account.signOut(this)
        }
        // Nothing can be listed before the passphrase, so being signed in is all there is to wait for.
        Account.signIn(server, e2eUser, e2ePassword, "e2e-2-sign-in") { it.settings.value.loggedIn }

        FeatureRun.on(
            "e2e-3-encrypted-account",
            beforeRows = { app -> FeatureRun.unlockIfAsked(app, mustAsk = true) },
        ) {
            val label = "uitest-e2e-${System.currentTimeMillis()}"
            step("Create a password in the encrypted account") {
                val created = createPassword(label, "e2e.user", SECRET)
                assertEquals("The server's copy is not marked as encrypted.", CseCryptoManager.CSE_TYPE, created.cseType)
                assertEquals("The password does not read back as typed.", SECRET, created.password)
            }
            step("Its details do not offer sharing") {
                openEntry(label)
                assertNull(app.findOnAnyWindow(R.id.add_share_recipient))
            }
            step("Delete it") { deleteOpenEntry(label) }
            Account.signOut(this)
        }

        Account.signIn(server, user, password, "e2e-4-back")
    }

    private companion object {
        const val SECRET = "Ui-Test-E2e-1"
    }
}
