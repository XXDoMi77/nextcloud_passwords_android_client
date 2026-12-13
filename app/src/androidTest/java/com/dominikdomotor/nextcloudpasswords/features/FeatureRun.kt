package com.dominikdomotor.nextcloudpasswords.features

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.ListView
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
 * run shows the screen it failed on rather than only the line. The pictures land in the app's cache directory under
 * `feature-shots/<test name>/` - the cache rather than the files directory, which signing out empties - numbered in the order the steps ran.
 */
class FeatureRun
private constructor(val app: AppDriver, val storage: StorageManager, val shots: File) {
    private val camera = ScreenCamera(shots, app)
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
        fillAndSaveNewPassword(label, username, secret)
        val created = waitForStored(label) { !PendingPasswordStore.isPending(it) }
        assertNotNull("'$label' never came back from the server with an id of its own.", created)
        return created!!
    }

    /** Fills in the sheet the + button opens and saves it, without waiting for where the entry ends up. */
    fun fillAndSaveNewPassword(label: String, username: String, secret: String) {
        app.click(R.id.add_password_floatingactionbutton)
        app.waitForDialog()
        // Until the sheet's own fields are there: a message still fading from the step before is a window too, and
        // it can be taken for the sheet.
        assertTrue(
            "The create sheet never showed its fields.",
            app.waitUntil { runCatching { app.fieldWithHint(app.string(R.string.label)) }.isSuccess },
        )
        app.type(app.fieldWithHint(app.string(R.string.label)), label)
        app.type(app.fieldWithHint(app.string(R.string.username)), username)
        app.type(app.fieldWithHint(app.string(R.string.password)), secret)
        app.clickDescription(app.string(R.string.save_password))
        assertTrue("The create sheet did not close after saving.", app.waitUntil { app.dialogRoot() == null })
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

    /**
     * Shares the entry whose details card is open with [recipient], and waits for the server to have recorded it.
     *
     * Returns once a share with that account is among the stored shares; whether the server has also processed it
     * is for the caller to wait on.
     */
    fun shareOpenEntryWith(recipient: String) {
        app.clickOnAnyWindow(R.id.add_share_recipient)
        assertTrue(
            "The recipient search never opened.",
            app.waitUntil { app.findOnAnyWindow(R.id.share_recipient_search) != null },
        )
        app.type(app.findOnAnyWindow(R.id.share_recipient_search) as EditText, recipient)
        var row = -1
        assertTrue(
            "Searching for '$recipient' found nobody.",
            app.waitUntil(SERVER_WAIT_MILLIS) {
                row = recipientRow(recipient)
                row >= 0
            },
        )
        val list = app.findOnAnyWindow(R.id.share_recipient_list) as ListView
        AppDriver.onMain {
            list.performItemClick(list.getChildAt(row - list.firstVisiblePosition), row, list.getItemIdAtPosition(row))
        }
        assertTrue("Sharing did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.share)) })
        val before = storage.shares.value.size
        app.clickButton(app.string(R.string.share))
        assertTrue(
            "No share with '$recipient' came back from the server.",
            app.waitUntil(SERVER_WAIT_MILLIS) {
                storage.shares.value.size > before && storage.shares.value.any { it.receiver.id == recipient }
            },
        )
        assertTrue("The recipient search stayed open after sharing.", app.waitUntil { app.findOnAnyWindow(R.id.share_recipient_search) == null })
    }

    /** Where the suggestion for [recipient] sits in the search results, or -1 while it is not there. */
    private fun recipientRow(recipient: String): Int {
        val list = app.findOnAnyWindow(R.id.share_recipient_list) as? ListView ?: return -1
        var at = -1
        AppDriver.onMain {
            val adapter = list.adapter ?: return@onMain
            at = (0 until adapter.count).firstOrNull { adapter.getItem(it).toString().contains(recipient, ignoreCase = true) } ?: -1
        }
        return at
    }

    /** Deletes the entry whose details card is open, through the confirmation it asks for. */
    fun deleteOpenEntry(label: String) {
        // Waited for, on any window: the card can be up a moment before it has the focus a plain search goes by.
        assertTrue(
            "The details of '$label' have no delete button.",
            app.waitUntil { app.clickDescribedExactly(app.string(R.string.delete_password)) },
        )
        assertTrue("Deleting did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
        app.clickButton(app.string(R.string.yes))
        assertTrue(
            "'$label' is still stored after deleting it.",
            app.waitUntil(SERVER_WAIT_MILLIS) { storage.passwords.value.none { it.label == label } },
        )
    }

    companion object {
        const val SERVER_WAIT_MILLIS = 30_000L
        private const val ASK_WAIT_MILLIS = 4_000L
        private const val REPAINT_WAIT_MILLIS = 6_000L
        private const val SHOTS_DIR = "feature-shots"

        fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

        /** Launches the app, checks it is signed in to the named test server, and hands the run to [body]. */
        /**
         * Types the passphrase of an end-to-end encrypted account if the app asks for it.
         *
         * Only with the runner argument `e2ePassphrase`, and only for the few seconds the question takes to appear;
         * an account without encryption never asks.
         */
        fun unlockIfAsked(app: AppDriver, mustAsk: Boolean = false) {
            val passphrase = argument("e2ePassphrase")
            if (passphrase.isNullOrBlank()) return
            val hint = app.string(R.string.e2e_passphrase)
            val asked = app.waitUntil(if (mustAsk) SERVER_WAIT_MILLIS else ASK_WAIT_MILLIS) { app.editTextWithHint(hint) != null }
            if (mustAsk) assertTrue("The encrypted account never asked for its passphrase.", asked)
            if (!asked) return
            app.type(app.editTextWithHint(hint)!!, passphrase)
            app.clickButton(app.string(R.string.unlock))
            assertTrue(
                "The passphrase did not unlock the account.",
                app.waitUntil(SERVER_WAIT_MILLIS) { app.editTextWithHint(hint) == null },
            )
        }

        fun on(testName: String, beforeRows: (AppDriver) -> Unit = ::unlockIfAsked, body: FeatureRun.() -> Unit) {
            val expectedServer = argument("server")
            assumeTrue("No `server` argument: not touching whatever account is signed in.", !expectedServer.isNullOrBlank())

            val context: Context = ApplicationProvider.getApplicationContext()
            val shots = File(File(context.cacheDir, SHOTS_DIR), testName).apply { deleteRecursively() }

            ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
                lateinit var storage: StorageManager
                scenario.onActivity { storage = it.storageManager }
                // A lock left on by a run that died half way would shut this one out before it started.
                scenario.onActivity { it.appLock.remove() }
                var app = AppDriver(scenario)
                val firstSync = storage.settings.value.serverThemeColor.isBlank()
                beforeRows(app)
                assertTrue("The app is not signed in, or the list never loaded.", app.waitForRows())
                if (firstSync) {
                    // The first sync of an account brings the server's colour, and the screen restarts once to wear
                    // it. Whatever was found on the old screen is gone then, so the run starts on the new one.
                    app.waitUntil(REPAINT_WAIT_MILLIS) { storage.settings.value.serverThemeColor.isNotBlank() }
                    if (app.waitUntil(REPAINT_WAIT_MILLIS) { app.restarted() }) {
                        app = AppDriver(scenario)
                        assertTrue("The list did not come back after the repaint.", app.waitForRows())
                    }
                }
                val server = storage.settings.value.server
                assumeTrue(
                    "Signed in to $server, which is not the test server '$expectedServer'.",
                    server.contains(expectedServer!!),
                )
                FeatureRun(app, storage, shots).body()
            }
        }
    }
}
