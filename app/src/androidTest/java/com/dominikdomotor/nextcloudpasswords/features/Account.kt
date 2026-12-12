package com.dominikdomotor.nextcloudpasswords.features

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.dominikdomotor.nextcloudpasswords.activities.LoginActivity
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.EnterServerURLActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.managers.network.createHttpsConnection
import java.io.File
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * Signs the app out of one account and into another, the way a user would as far as the app can be driven.
 *
 * Signing out goes through the settings screen and its confirmation. Signing in types the address into the server
 * screen and submits it, which starts the login and opens the server's page in a browser. The browser is another app
 * and is left alone; what it would send back at the end - the `nc://login` link carrying an app password - is
 * delivered from here, with an app password asked of the server directly. Everything on the app's side of the link is
 * the real thing.
 */
object Account {
    private const val FIRST_SYNC_MILLIS = 90_000L

    /** Signs out through the settings. Ends the run's screen: signing out closes it. */
    fun signOut(run: FeatureRun) =
        with(run) {
            step("Open the settings") { app.switchTab(R.id.navigation_settings, R.id.logoutSetting) }
            step("Ask to sign out") {
                app.click(R.id.logoutSetting)
                assertTrue("Signing out did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
            }
            // Not a step: there is nothing left of the screen to photograph afterwards.
            app.clickButton(app.string(R.string.yes))
            assertTrue(
                "The app is still signed in after signing out.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { !storage.settings.value.loggedIn },
            )
            assertTrue("Signing out left passwords on the device.", storage.passwords.value.isEmpty())
        }

    /** Signs in as [user] and waits for the first sync, which has to bring [expecting] to count as done. */
    fun signIn(
        server: String,
        user: String,
        password: String,
        shotsName: String,
        expecting: (StorageManager) -> Boolean = { it.passwords.value.isNotEmpty() },
    ) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val shots = File(File(context.cacheDir, "feature-shots"), shotsName)

        ActivityScenario.launch(EnterServerURLActivity::class.java).use { scenario ->
            val app = AppDriver(scenario)
            lateinit var storage: StorageManager
            var input: EditText? = null
            scenario.onActivity {
                storage = it.storageManager
                input = it.findViewById(R.id.URL_input)
            }
            app.type(checkNotNull(input), server)
            ScreenCamera(shots, app).shoot("sign-in-as-$user")
            app.click(R.id.enter_URL_button)
            // A test server with a certificate of its own asks to have it trusted first, as it would a user.
            val trust = app.string(R.string.trust_certificate)
            assertTrue(
                "Submitting the address did not start a login.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) {
                    if (app.shownButton(trust)) app.clickButton(trust)
                    storage.settings.value.loginInProgress
                },
            )
            val appPassword = requestAppPassword(storage, server, user, password)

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
                "Signed in as $user, but the first sync did not bring what was expected.",
                app.waitUntil(FIRST_SYNC_MILLIS) { expecting(storage) },
            )
            // The login screen hands over to the list on its own. Until that has happened, starting the list from a
            // test collides with it, and the start never returns.
            assertTrue(
                "The app did not open its list after signing in.",
                app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { listIsUp() },
            )
        }
    }

    private fun listIsUp(): Boolean {
        var up = false
        AppDriver.onMain {
            val registry = ActivityLifecycleMonitorRegistry.getInstance()
            up = Stage.entries.any { stage ->
                stage != Stage.DESTROYED && registry.getActivitiesInStage(stage).any { it is OverviewActivity && !it.isFinishing }
            } && registry.getActivitiesInStage(Stage.RESUMED).none { it is LoginActivity }
        }
        return up
    }

    /** Asks the server for an app password, the way its login page does on the user's behalf. */
    private fun requestAppPassword(storage: StorageManager, server: String, user: String, password: String): String {
        // Through the app's own connection, so a certificate trusted on the server screen is trusted here too.
        val connection = createHttpsConnection(URL("$server/ocs/v2.php/core/getapppassword?format=json"), storage)
        val credentials = Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP)
        connection.setRequestProperty("Authorization", "Basic $credentials")
        connection.setRequestProperty("OCS-APIRequest", "true")
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(body).getJSONObject("ocs").getJSONObject("data").getString("apppassword")
    }
}
