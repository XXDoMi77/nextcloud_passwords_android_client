package com.dominikdomotor.nextcloudpasswords.features

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.ui.PasswordListAdapter
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue

/**
 * One run of a feature test: the signed-in app, the steps taken in it, and a picture of each.
 *
 * These tests write to the account the app is signed in to, so a run refuses to start by accident. It needs the
 * runner argument `server` and goes ahead only when the signed-in account's address contains it - a test instance,
 * named on purpose:
 *
 *     -e server <host of the test instance>
 *
 * Every step is photographed when it ends, and photographed again with `FAILED` in the name if it throws, so a failed
 * run shows the screen it failed on rather than only the line. The pictures land in the app's files directory under
 * `feature-shots/<test name>/`, numbered in the order the steps ran.
 */
class FeatureRun
private constructor(val app: AppDriver, val storage: StorageManager, private val camera: ScreenCamera) {
    private var stepNumber = 0

    /** Runs [action] as the step called [name], and photographs the screen it leaves behind. */
    fun <T> step(name: String, action: () -> T): T {
        stepNumber++
        val file = "%02d-%s".format(stepNumber, name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'))
        try {
            return action().also { shoot(file) }
        } catch (failure: Throwable) {
            runCatching { shoot("$file-FAILED") }
            throw AssertionError("Step $stepNumber, '$name', failed: ${failure.message}", failure)
        }
    }

    private fun shoot(file: String) = camera.shoot(file, withDialog = app.dialogRoot() != null)

    /** Creates an entry through the sheet the + button opens and waits for the server's copy of it. */
    fun createPassword(label: String, username: String, secret: String): Password {
        app.click(R.id.add_password_floatingactionbutton)
        app.waitForDialog()
        app.type(app.fieldWithHint(app.string(R.string.label)), label)
        app.type(app.fieldWithHint(app.string(R.string.username)), username)
        app.type(app.fieldWithHint(app.string(R.string.password)), secret)
        app.clickDescription(app.string(R.string.save_password))
        assertTrue("The create sheet did not close after saving.", app.waitUntil { app.dialogRoot() == null })
        val created = waitForStored(label) { !PendingPasswordStore.isPending(it) }
        assertNotNull("'$label' never came back from the server with an id of its own.", created)
        return created!!
    }

    /** The stored entry labelled [label] once it satisfies [condition], or null if it never does. */
    fun waitForStored(label: String, condition: (Password) -> Boolean = { true }): Password? {
        var found: Password? = null
        app.waitUntil(SERVER_WAIT_MILLIS) {
            found = storage.passwords.value.firstOrNull { it.label == label && condition(it) }
            found != null
        }
        return found
    }

    /** Opens the entry labelled [label] from the password list, through its row's own listener. */
    fun openEntry(label: String) {
        var index = -1
        assertTrue(
            "'$label' never appeared in the list.",
            app.waitUntil {
                var at = -1
                app.act(R.id.recyclerview_passwords) { list ->
                    val entries = (list as RecyclerView).adapter as PasswordListAdapter
                    at = entries.currentList.indexOfFirst { it.label == label }
                    if (at >= 0) list.scrollToPosition(at)
                }
                index = at
                at >= 0
            },
        )
        assertTrue(
            "The '$label' row was never laid out.",
            app.waitUntil {
                var clicked = false
                app.act(R.id.recyclerview_passwords) { list ->
                    val row =
                        (list as RecyclerView)
                            .findViewHolderForAdapterPosition(index)
                            ?.itemView
                            ?.findViewById<View>(R.id.constraint_layout_cardview_password)
                    if (row != null) {
                        row.performClick()
                        clicked = true
                    }
                }
                clicked
            },
        )
        app.waitForDialog()
    }

    /** Deletes the entry whose details card is open, through the confirmation it asks for. */
    fun deleteOpenEntry(label: String) {
        app.clickDescription(app.string(R.string.delete_password))
        assertTrue("Deleting did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
        app.clickButton(app.string(R.string.yes))
        assertTrue(
            "'$label' is still stored after deleting it.",
            app.waitUntil(SERVER_WAIT_MILLIS) { storage.passwords.value.none { it.label == label } },
        )
    }

    companion object {
        const val SERVER_WAIT_MILLIS = 30_000L
        private const val SHOTS_DIR = "feature-shots"

        fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

        /** Launches the app, checks it is signed in to the named test server, and hands the run to [body]. */
        fun on(testName: String, body: FeatureRun.() -> Unit) {
            val expectedServer = argument("server")
            assumeTrue("No `server` argument: not touching whatever account is signed in.", !expectedServer.isNullOrBlank())

            val context: Context = ApplicationProvider.getApplicationContext()
            val shots = File(File(context.filesDir, SHOTS_DIR), testName).apply { deleteRecursively() }

            ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
                lateinit var storage: StorageManager
                scenario.onActivity { storage = it.storageManager }
                val app = AppDriver(scenario)
                assertTrue("The app is not signed in, or the list never loaded.", app.waitForRows())
                val server = storage.settings.value.server
                assumeTrue(
                    "Signed in to $server, which is not the test server '$expectedServer'.",
                    server.contains(expectedServer!!),
                )
                FeatureRun(app, storage, ScreenCamera(shots, app)).body()
            }
        }
    }
}
