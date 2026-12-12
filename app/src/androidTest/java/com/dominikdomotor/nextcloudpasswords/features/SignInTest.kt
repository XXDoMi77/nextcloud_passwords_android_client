package com.dominikdomotor.nextcloudpasswords.features

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.EnterServerURLActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Signs the app out and back in, and checks that the first sync after signing in fills the list.
 *
 * Signing out goes through the settings screen and its confirmation. Signing in goes through the server screen as
 * far as the app can be driven: the address is typed and submitted, which starts the login and opens the server's
 * page in a browser. The browser is another app and is left alone; what it would send back at the end - the
 * `nc://login` link carrying an app password - is delivered by the test instead, with an app password it asks the
 * server for itself. Everything on the app's side of the link is the real thing.
 *
 * Needs the account's login and password as runner arguments `user` and `password`, next to `server`. Signing out
 * revokes the app password on the server, so a failed run leaves the app signed out.
 */
@RunWith(AndroidJUnit4::class)
class SignInTest {
    @Test
    fun theAppSignsOutAndBackIn() {
        val user = FeatureRun.argument("user")
        val password = FeatureRun.argument("password")
        assumeTrue("No `user` and `password` arguments: cannot sign back in.", !user.isNullOrBlank() && !password.isNullOrBlank())

        var server = ""
        lateinit var storage: StorageManager
        FeatureRun.on("sign-in") {
            storage = this.storage
            server = storage.settings.value.server
            step("Open the settings") { app.switchTab(R.id.navigation_settings, R.id.logoutSetting) }
            step("Ask to sign out") {
                app.click(R.id.logoutSetting)
                assertTrue("Signing out did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
            }
            // Not a step: signing out closes this screen, and there is nothing left of it to photograph.
            app.clickButton(app.string(R.string.yes))
            assertTrue(
                "The app is still signed in after signing out.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { !storage.settings.value.loggedIn },
            )
            assertTrue("Signing out left passwords on the device.", storage.passwords.value.isEmpty())
        }

        val appPassword = requestAppPassword(server, user!!, password!!)
        val context: Context = ApplicationProvider.getApplicationContext()
        val shots = File(File(context.filesDir, "feature-shots"), "sign-in")

        ActivityScenario.launch(EnterServerURLActivity::class.java).use { scenario ->
            val app = AppDriver(scenario)
            val camera = ScreenCamera(shots, app)
            var input: EditText? = null
            scenario.onActivity { input = it.findViewById(R.id.URL_input) }
            app.type(checkNotNull(input), server)
            camera.shoot("03-enter-the-server")
            app.click(R.id.enter_URL_button)
            assertTrue(
                "Submitting the address did not start a login.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.settings.value.loginInProgress },
            )

            // What the server's page hands back once access is granted.
            val link = Uri.parse("nc://login/server:$server&user:$user&password:$appPassword")
            context.startActivity(
                Intent(Intent.ACTION_VIEW, link).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            assertTrue(
                "The app did not sign in from the return link.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.settings.value.loggedIn },
            )
            assertEquals(user, storage.settings.value.username)
            assertTrue(
                "Signed in, but the first sync never brought any passwords.",
                app.waitUntil(FIRST_SYNC_MILLIS) { storage.passwords.value.isNotEmpty() },
            )
        }
    }

    /** Asks the server for an app password, the way its login page does on the user's behalf. */
    private fun requestAppPassword(server: String, user: String, password: String): String {
        val connection = URL("$server/ocs/v2.php/core/getapppassword?format=json").openConnection() as HttpsURLConnection
        val credentials = Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP)
        connection.setRequestProperty("Authorization", "Basic $credentials")
        connection.setRequestProperty("OCS-APIRequest", "true")
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(body).getJSONObject("ocs").getJSONObject("data").getString("apppassword")
    }

    private companion object {
        const val FIRST_SYNC_MILLIS = 90_000L
    }
}
