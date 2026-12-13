package com.dominikdomotor.nextcloudpasswords.features.account

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.Account
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Signs the app out and back in, and checks that the first sync after signing in fills the list.
 *
 * Driven as [Account] describes. Needs the account's login and password as runner arguments `user` and `password`,
 * next to `server`. Signing out revokes the app password on the server, so a failed run leaves the app signed out.
 */
@RunWith(AndroidJUnit4::class)
class SignInTest {
    @Test
    fun theAppSignsOutAndBackIn() {
        val user = FeatureRun.argument("user")
        val password = FeatureRun.argument("password")
        assumeTrue("No `user` and `password` arguments: cannot sign back in.", !user.isNullOrBlank() && !password.isNullOrBlank())

        // With `signedOut` the app is taken to be signed out already, which is where a failed run leaves it; the
        // address then comes from `server`, which has to be the full one.
        var server = FeatureRun.argument("server").orEmpty()
        if (FeatureRun.argument("signedOut") != "true") {
            FeatureRun.on("sign-in") {
                server = storage.settings.value.server
                Account.signOut(this)
            }
        }
        Account.signIn(server, user!!, password!!, "sign-in")
    }
}
