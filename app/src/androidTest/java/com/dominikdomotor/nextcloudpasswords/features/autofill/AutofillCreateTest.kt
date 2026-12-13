package com.dominikdomotor.nextcloudpasswords.features.autofill

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.autofill.AutofillCreateActivity
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the "Create login" suggestion opens: the create sheet with the site, its address, the typed username and a
 * generated password, which on saving stores the entry and hands its values back for the form.
 *
 * It starts where the autofill service leaves off, with the screen the suggestion opens. That the service offers the
 * row where nothing matches, and that the system fills what comes back, is the autofill framework's side and cannot
 * be driven from inside the app.
 */
@RunWith(AndroidJUnit4::class)
class AutofillCreateTest {
    @Test
    fun theCreateSuggestionStoresALoginAndHandsItBack() =
        FeatureRun.on("autofill-create") {
            lateinit var fieldId: AutofillId
            app.scenario.onActivity { fieldId = it.window.decorView.autofillId }
            val context: Context = ApplicationProvider.getApplicationContext()
            fun suggestionFor(label: String) =
                Intent(context, AutofillCreateActivity::class.java)
                    .putParcelableArrayListExtra(AutofillCreateActivity.EXTRA_USERNAME_IDS, arrayListOf(fieldId))
                    .putParcelableArrayListExtra(AutofillCreateActivity.EXTRA_PASSWORD_IDS, arrayListOf(fieldId))
                    .putExtra(AutofillCreateActivity.EXTRA_LABEL, label)
                    .putExtra(AutofillCreateActivity.EXTRA_URL, ADDRESS)
                    .putExtra(AutofillCreateActivity.EXTRA_USERNAME, USERNAME)

            val kept = "uitest-created-${System.currentTimeMillis()}"
            step("The suggestion opens the sheet filled in, and saving stores and fills") {
                val answer = tap(suggestionFor(kept))
                assertTrue("The sheet never opened with the site in it.", app.waitUntil { field(R.string.label)?.text?.toString() == kept })
                assertEquals(USERNAME, field(R.string.username)!!.text.toString())
                assertEquals(ADDRESS, field(R.string.url)!!.text.toString())
                val generated = field(R.string.password)!!.text.toString()
                assertTrue("No password was generated.", generated.isNotEmpty())
                assertNull("Values were handed over before anything was saved.", answer())

                assertTrue(app.waitUntil { app.clickDescribedExactly(app.string(R.string.save_password)) })
                assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                assertEquals(Activity.RESULT_OK, answer()!!.resultCode)
                assertNotNull("Nothing to fill came back.", filled(answer()!!.data))
                val stored = waitForStored(kept) { !PendingPasswordStore.isPending(it) }
                assertNotNull("The new login never reached the server.", stored)
                assertEquals("What was stored is not what was shown.", generated, stored!!.password)
                assertEquals(USERNAME, stored.username)
                assertEquals(ADDRESS, stored.url)
                settle()
            }

            val dropped = "uitest-created-dropped-${System.currentTimeMillis()}"
            step("Closing the sheet stores nothing and fills nothing") {
                val answer = tap(suggestionFor(dropped))
                assertTrue("The sheet never opened.", app.waitUntil { field(R.string.label)?.text?.toString() == dropped })
                val yes = app.string(R.string.yes)
                app.clickOnAnyWindow(R.id.imageButtonCloseRow)
                assertTrue("Leaving a filled sheet did not ask first.", app.waitUntil { app.shownButton(yes) })
                app.clickButton(yes)
                assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                assertEquals("Closing still filled.", Activity.RESULT_CANCELED, answer()!!.resultCode)
                assertNull(filled(answer()!!.data))
                assertTrue("A login that was not saved was stored.", storage.passwords.value.none { it.label == dropped })
                settle()
            }

            step("Delete it") {
                openEntry(kept)
                deleteOpenEntry(kept)
            }
        }

    /** Opens what a tapped suggestion opens, the way the system does: for a result. Null until there is an answer. */
    private fun FeatureRun.tap(intent: Intent): () -> ActivityResult? {
        var answer: ActivityResult? = null
        app.scenario.onActivity { activity ->
            (activity as ComponentActivity)
                .activityResultRegistry
                .register("autofill-create-test-${System.nanoTime()}", ActivityResultContracts.StartActivityForResult()) {
                    answer = it
                }
                .launch(intent)
        }
        return { answer }
    }

    private fun FeatureRun.field(hint: Int): EditText? = app.editTextWithHint(app.string(hint))

    /** Waits for the see-through screen and its sheet to be gone, so the next step starts from the app. */
    private fun FeatureRun.settle() {
        assertTrue("The screens autofill opened never went away.", app.waitUntil { app.dialogRoot() == null })
    }

    @Suppress("DEPRECATION")
    private fun filled(result: Intent?): Dataset? = result?.getParcelableExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT)

    private companion object {
        const val ADDRESS = "https://signup.example.org"
        const val USERNAME = "new.user"
    }
}
