package com.dominikdomotor.nextcloudpasswords.features.autofill

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.BaseActivity
import com.dominikdomotor.nextcloudpasswords.activities.LockActivity
import com.dominikdomotor.nextcloudpasswords.autofill.AutofillUnlockActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What a tapped autofill suggestion opens while the app lock is set: it has to ask for the lock before it hands the
 * entry's values over, and hand over nothing if the lock is not given.
 *
 * It starts where the autofill service leaves off, with the screen a locked suggestion opens. That the service gives
 * out locked suggestions in the first place, and that the system fills what comes back, is the autofill framework's
 * side and cannot be driven from inside the app.
 */
@RunWith(AndroidJUnit4::class)
class AutofillLockTest {
    @Test
    fun aLockedSuggestionAsksForTheLockBeforeItFills() =
        FeatureRun.on("autofill-lock") {
            lateinit var appLock: AppLock
            lateinit var fieldId: AutofillId
            app.scenario.onActivity {
                appLock = (it as BaseActivity).appLock
                fieldId = it.window.decorView.autofillId
            }
            val entry = storage.passwords.value.first()
            val context: Context = ApplicationProvider.getApplicationContext()
            fun suggestionFor(passwordId: String) =
                Intent(context, AutofillUnlockActivity::class.java)
                    .putExtra(AutofillUnlockActivity.EXTRA_PASSWORD_ID, passwordId)
                    .putParcelableArrayListExtra(AutofillUnlockActivity.EXTRA_PASSWORD_IDS, arrayListOf(fieldId))

            try {
                // The app itself stays open: it is the suggestion that has to ask, whatever the app is doing.
                runBlocking { appLock.set(PIN, AppLockKind.PIN) }

                step("A tapped suggestion asks for the PIN and then fills") {
                    val answer = tap(suggestionFor(entry.id))
                    assertTrue("The lock was not asked for.", app.waitUntil { lockField() != null })
                    assertNull("Values were handed over before the lock was given.", answer())
                    app.type(lockField()!!, PIN)
                    val field = lockField()!!
                    AppDriver.onMain { field.onEditorAction(EditorInfo.IME_ACTION_DONE) }
                    assertTrue("The right PIN did not release the entry.", app.waitUntil { answer() != null })
                    assertEquals(Activity.RESULT_OK, answer()!!.resultCode)
                    assertNotNull("Nothing to fill came back.", filled(answer()!!.data))
                    settle()
                }

                step("A second fill straight afterwards does not ask again") {
                    val answer = tap(suggestionFor(entry.id))
                    assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                    assertEquals(Activity.RESULT_OK, answer()!!.resultCode)
                    assertNotNull("Nothing to fill came back.", filled(answer()!!.data))
                    assertNull("The lock was asked for a moment after it was given.", lockField())
                    settle()
                }

                step("Backing out of the lock fills nothing") {
                    appLock.endAutofillGrace()
                    val answer = tap(suggestionFor(entry.id))
                    assertTrue("The lock was not asked for.", app.waitUntil { lockField() != null })
                    AppDriver.onMain {
                        ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(Stage.RESUMED)
                            .filterIsInstance<LockActivity>()
                            .forEach { (it as ComponentActivity).onBackPressedDispatcher.onBackPressed() }
                    }
                    assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                    assertEquals("Backing out still filled.", Activity.RESULT_CANCELED, answer()!!.resultCode)
                    assertNull("Values came back without the lock.", filled(answer()!!.data))
                    settle()
                }

                step("Without a lock a suggestion fills at once") {
                    appLock.remove()
                    val answer = tap(suggestionFor(entry.id))
                    assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                    assertEquals(Activity.RESULT_OK, answer()!!.resultCode)
                    assertNotNull("Nothing to fill came back.", filled(answer()!!.data))
                    assertNull("The lock was asked for with no lock set.", lockField())
                    settle()
                }

                step("An entry that is gone fills nothing") {
                    val answer = tap(suggestionFor("no-such-entry"))
                    assertTrue("Nothing came back.", app.waitUntil { answer() != null })
                    assertEquals(Activity.RESULT_CANCELED, answer()!!.resultCode)
                    settle()
                }
            } finally {
                appLock.remove()
            }
        }

    /**
     * Opens what a tapped suggestion opens, the way the system does: for a result.
     *
     * Returns a way to ask for the answer, which is null until there is one.
     */
    private fun FeatureRun.tap(intent: Intent): () -> ActivityResult? {
        var answer: ActivityResult? = null
        app.scenario.onActivity { activity ->
            (activity as ComponentActivity)
                .activityResultRegistry
                .register("autofill-lock-test-${System.nanoTime()}", ActivityResultContracts.StartActivityForResult()) {
                    answer = it
                }
                .launch(intent)
        }
        return { answer }
    }

    /** Waits for the see-through screen, and the lock screen over it, to be gone, so the picture is of the app. */
    private fun FeatureRun.settle() {
        assertTrue("The screens autofill opened never went away.", app.waitUntil { app.dialogRoot() == null })
    }

    private fun FeatureRun.lockField(): EditText? = app.findOnAnyWindow(R.id.lockSecret) as? EditText

    @Suppress("DEPRECATION")
    private fun filled(result: Intent?): Dataset? = result?.getParcelableExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT)

    private companion object {
        const val PIN = "2580"
    }
}
