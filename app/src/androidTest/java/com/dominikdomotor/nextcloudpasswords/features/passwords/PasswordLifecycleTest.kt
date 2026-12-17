package com.dominikdomotor.nextcloudpasswords.features.passwords

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import android.text.method.PasswordTransformationMethod
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Walks one password through its whole life against a real server: created, looked at, edited, starred, deleted.
 *
 * Driven through the screens a user goes through, and checked against what the server sent back rather than against
 * what the screen shows. An entry only gets a server id by having been stored there, so "it has one, and the list
 * the server returned contains it" is the evidence that the create reached the server.
 *
 * Guarded and photographed as [FeatureRun] describes.
 */
@RunWith(AndroidJUnit4::class)
class PasswordLifecycleTest {
    @Test
    fun aPasswordIsCreatedShownEditedAndDeleted() =
        FeatureRun.on("password-lifecycle") {
            val label = "uitest-${System.currentTimeMillis()}"

            val created =
                step("Create a password") {
                    createPassword(label, FIRST_USERNAME, SECRET).also {
                        assertEquals(FIRST_USERNAME, it.username)
                        assertEquals(SECRET, it.password)
                    }
                }

            step("Open it and reveal the password") {
                openEntry(label)
                val secretField = app.fieldWithHint(app.string(R.string.password))
                if (storage.settings.value.hidePasswords) {
                    assertTrue(
                        "The details card opened with the password readable.",
                        secretField.transformationMethod is PasswordTransformationMethod,
                    )
                    app.revealPassword(app.string(R.string.password))
                }
                assertFalse(
                    "The password is still masked after the eye.",
                    secretField.transformationMethod is PasswordTransformationMethod,
                )
                assertEquals(SECRET, secretField.text.toString())
            }

            step("Edit the username") {
                // The pencil opens the fields, and the same pencil saves them.
                app.clickDescription(app.string(R.string.edit_password))
                app.type(app.fieldWithHint(app.string(R.string.username)), SECOND_USERNAME)
                app.clickDescription(app.string(R.string.edit_password))
                val edited = waitForStored(label) { it.username == SECOND_USERNAME }
                assertNotNull("The edited username never reached the stored entry.", edited)
                assertEquals("The edit made a second entry instead of changing the first.", created.id, edited!!.id)
            }

            step("Mark it as a favourite") {
                if (app.dialogRoot() == null) openEntry(label)
                app.clickOnAnyWindow(R.id.imageButtonStar)
                assertNotNull(
                    "The star never reached the stored entry.",
                    waitForStored(label) { it.favorite },
                )
            }

            step("An edit on the same card keeps the star") {
                // The star and the pencil each send the whole entry; the second has to start from the first's result.
                app.clickDescription(app.string(R.string.edit_password))
                app.type(app.fieldWithHint(app.string(R.string.username)), THIRD_USERNAME)
                app.clickDescription(app.string(R.string.edit_password))
                val edited = waitForStored(label) { it.username == THIRD_USERNAME }
                assertNotNull("The second edit never reached the stored entry.", edited)
                assertTrue("Saving an edit took the star back.", edited!!.favorite)
            }

            step("Delete it") {
                if (app.dialogRoot() == null) openEntry(label)
                deleteOpenEntry(label)
            }
        }

    private companion object {
        const val FIRST_USERNAME = "first.user"
        const val SECOND_USERNAME = "second.user"
        const val THIRD_USERNAME = "third.user"
        const val SECRET = "Ui-Test-Secret-1"
    }
}
