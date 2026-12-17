package com.dominikdomotor.nextcloudpasswords.features.autofill

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.SavePasswordActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.data.AutofillSaveDraft
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            AutofillSaveDraft(EncryptedFileManager(context)).park(draft)

            ActivityScenario.launch(SavePasswordActivity::class.java).use { scenario ->
                val sheet = AppDriver(scenario)
                val camera = ScreenCamera(shots, sheet)
                chooseNewEntry(sheet)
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

    /**
     * A captured login is more often a changed password than a new account. The entry it belongs to is picked from
     * a list - here through the search, the entry having no address to be matched by - and what saving would change
     * is shown marked before it is saved: onto that entry, and into no second one.
     */
    @Test
    fun aCapturedLoginUpdatesTheEntryItBelongsTo() =
        FeatureRun.on("autofill-save-update") {
            val label = "uitest-updated-${System.currentTimeMillis()}"
            val address = "https://uitest-update.example.org"
            val context: Context = ApplicationProvider.getApplicationContext()
            val existing = step("An entry without an address") { createPassword(label, "update.user", "Ui-Test-Old-1") }
            AutofillSaveDraft(EncryptedFileManager(context))
                .park(Password(label = CAPTURED_LABEL, username = "update.user", password = SECRET, url = address))

            ActivityScenario.launch(SavePasswordActivity::class.java).use { scenario ->
                val sheet = AppDriver(scenario)
                val camera = ScreenCamera(shots, sheet)
                val search = sheet.string(R.string.entry_chooser_search)
                assertTrue("Nothing asked where the login goes.", sheet.waitUntil { sheet.shownTextOnAnyWindow(search) })
                camera.shoot("00-where-does-it-go", withDialog = true)
                sheet.clickExactText(search)
                val hint = sheet.string(R.string.entry_chooser_search_hint)
                assertTrue("The search did not open.", sheet.waitUntil { sheet.editTextWithHint(hint) != null })

                step("Back from the search is the list again") {
                    sheet.clickButton(sheet.string(R.string.entry_chooser_back))
                    assertTrue(sheet.waitUntil { sheet.shownTextOnAnyWindow(search) })
                    sheet.clickExactText(search)
                    assertTrue(sheet.waitUntil { sheet.editTextWithHint(hint) != null })
                }

                // Part of the name only: typed out in full, the field would read the same as the row to be tapped.
                sheet.type(sheet.editTextWithHint(hint)!!, label.removePrefix("uitest-"))
                assertTrue("The search did not find the entry.", sheet.waitUntil { sheet.shownTextOnAnyWindow(label) })
                sheet.clickExactTextOnTop(label)

                val password = sheet.string(R.string.password)
                assertTrue(
                    "The review of the change never opened.",
                    // The fields as well as the title: the title is up a moment before the sheet has taken over
                    // from the list that is closing, and a field read in between is not found.
                    sheet.waitUntil {
                        sheet.shownTextOnAnyWindow(sheet.string(R.string.update_password)) &&
                            runCatching { sheet.fieldWithHint(sheet.string(R.string.label)) }.isSuccess
                    },
                )
                assertEquals("The entry lost its name.", label, sheet.fieldWithHint(sheet.string(R.string.label)).text.toString())
                assertEquals(SECRET, sheet.fieldWithHint(password).text.toString())
                assertEquals(address, sheet.fieldWithHint(sheet.string(R.string.url)).text.toString())
                assertEquals(
                    "The new password is not marked as a change.",
                    sheet.string(R.string.field_changed_password),
                    sheet.layoutWithHint(password).helperText?.toString(),
                )
                assertEquals(
                    "An unchanged field is marked.",
                    null,
                    sheet.layoutWithHint(sheet.string(R.string.username)).helperText,
                )
                camera.shoot("01-what-would-change", withDialog = sheet.dialogRoot() != null)

                sheet.clickDescription(sheet.string(R.string.save_password))
                val saved = waitForStored(label) { it.password == SECRET }
                assertNotNull("The change never reached the entry.", saved)
                assertEquals("It went onto another entry.", existing.id, saved!!.id)
                assertEquals("The address was not taken over.", address, saved.url)
                assertTrue(
                    "The login was stored a second time as well.",
                    storage.passwords.value.none { it.label == CAPTURED_LABEL && it.username == "update.user" },
                )
            }

            step("Delete it") {
                openEntry(label)
                deleteOpenEntry(label)
            }
        }

    /** Answers the question of where a captured login goes with "a new entry", where the account has any to ask about. */
    private fun chooseNewEntry(driver: AppDriver) {
        val newEntry = driver.string(R.string.entry_chooser_new)
        val label = driver.string(R.string.label)
        driver.waitUntil { driver.shownTextOnAnyWindow(newEntry) || runCatching { driver.fieldWithHint(label) }.isSuccess }
        if (driver.shownTextOnAnyWindow(newEntry)) driver.clickExactText(newEntry)
    }

    /**
     * The hand-over to the review screen can fail - the system opens it through the app that was being filled, and
     * that app may be gone - which leaves the captured login parked. The app then has to offer it when it is next
     * opened, and both answers have to work: reviewing saves it, discarding removes it.
     */
    @Test
    fun aForgottenLoginIsOfferedWhenTheAppOpens() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val parked = AutofillSaveDraft(EncryptedFileManager(context))
        val file = File(context.filesDir, Keys.AUTOFILL_SAVE_DRAFT)

        // Parked, and old enough not to be taken for one whose review screen is about to open.
        fun forget(label: String) {
            parked.park(Password(label = label, username = "forgotten.user", password = SECRET, url = "https://example.org"))
            assertTrue(file.setLastModified(System.currentTimeMillis() - LONG_AGO_MILLIS))
        }

        try {
            val kept = "uitest-forgotten-${System.currentTimeMillis()}"
            forget(kept)
            FeatureRun.on("autofill-save-forgotten-review") {
                val review = app.string(R.string.review)
                step("The app offers the forgotten login") {
                    assertTrue("Nothing was offered.", app.waitUntil { app.shownButton(review) })
                }
                app.clickButton(review)
                chooseNewEntry(app)
                assertTrue(
                    "Reviewing did not open the sheet with the login in it.",
                    app.waitUntil {
                        runCatching { app.fieldWithHint(app.string(R.string.label)).text.toString() }.getOrNull() == kept
                    },
                )
                assertTrue(app.waitUntil { app.clickDescribedExactly(app.string(R.string.save_password)) })
                assertNotNull(
                    "The reviewed login never reached the server.",
                    waitForStored(kept) { !PendingPasswordStore.isPending(it) },
                )
                assertFalse("The login is still parked after being saved.", file.exists())
                step("Delete it") {
                    assertTrue("The list did not come back.", app.waitUntil { app.decor.hasWindowFocus() })
                    openEntry(kept)
                    deleteOpenEntry(kept)
                }
            }

            val dropped = "uitest-forgotten-dropped-${System.currentTimeMillis()}"
            forget(dropped)
            FeatureRun.on("autofill-save-forgotten-discard") {
                val discard = app.string(R.string.discard)
                step("The app offers the second forgotten login") {
                    assertTrue("Nothing was offered.", app.waitUntil { app.shownButton(discard) })
                }
                step("Discard it") {
                    app.clickButton(discard)
                    assertTrue("Discarding left the login parked.", app.waitUntil { !file.exists() })
                    assertTrue("A discarded login was stored.", storage.passwords.value.none { it.label == dropped })
                }
            }
        } finally {
            parked.discard()
        }
    }

    private companion object {
        const val LONG_AGO_MILLIS = 60_000L
        const val SECRET = "Ui-Test-Saved-1"
        const val CAPTURED_LABEL = "uitest-update.example.org"
    }
}
