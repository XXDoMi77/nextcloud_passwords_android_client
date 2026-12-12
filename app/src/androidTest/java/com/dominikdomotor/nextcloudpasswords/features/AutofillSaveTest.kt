package com.dominikdomotor.nextcloudpasswords.features

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.SavePasswordActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The screen that opens after "Save" in the system's autofill prompt: it shows what was captured, lets it be
 * corrected, and stores it.
 *
 * It starts where the autofill service leaves off, with a draft parked for the screen to pick up. The part before
 * that - the system's prompt, and reading the fields out of another app's form - belongs to the autofill framework
 * and cannot be driven from inside the app, so it is not covered here.
 */
@RunWith(AndroidJUnit4::class)
class AutofillSaveTest {
    @Test
    fun aCapturedLoginIsShownCorrectedAndSaved() =
        FeatureRun.on("autofill-save") {
            val label = "uitest-saved-${System.currentTimeMillis()}"
            val context: Context = ApplicationProvider.getApplicationContext()
            val draft = Password(label = label, username = "captured.user", password = SECRET, url = "https://example.org")
            EncryptedFileManager(context).store(Keys.AUTOFILL_SAVE_DRAFT, Gson().toJson(draft))

            ActivityScenario.launch(SavePasswordActivity::class.java).use { scenario ->
                val sheet = AppDriver(scenario)
                val camera = ScreenCamera(shots, sheet)
                assertTrue(
                    "The review sheet never opened.",
                    sheet.waitUntil { runCatching { sheet.fieldWithHint(sheet.string(R.string.label)) }.isSuccess },
                )
                assertEquals(label, sheet.fieldWithHint(sheet.string(R.string.label)).text.toString())
                assertEquals("captured.user", sheet.fieldWithHint(sheet.string(R.string.username)).text.toString())
                assertEquals(SECRET, sheet.fieldWithHint(sheet.string(R.string.password)).text.toString())
                camera.shoot("00-what-was-captured", withDialog = sheet.dialogRoot() != null)

                sheet.type(sheet.fieldWithHint(sheet.string(R.string.username)), "corrected.user")
                sheet.clickDescription(sheet.string(R.string.save_password))
                val saved = waitForStored(label) { !PendingPasswordStore.isPending(it) }
                assertNotNull("The reviewed entry never reached the server.", saved)
                assertEquals("The correction was not what got saved.", "corrected.user", saved!!.username)
                assertEquals(SECRET, saved.password)
            }

            step("Delete it") {
                openEntry(label)
                deleteOpenEntry(label)
            }
        }

    private companion object {
        const val SECRET = "Ui-Test-Saved-1"
    }
}
