package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.text.method.PasswordTransformationMethod
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.CustomField
import com.dominikdomotor.nextcloudpasswords.data.CustomFields
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Custom fields against a real server: added while creating a password, shown on its details, changed, joined by
 * a second one and removed again.
 *
 * Checked against the entry the server sent back, like the other feature tests: a field only counts as saved once
 * the stored entry carries it. That fields of another client's type survive an edit is `CustomFieldsTest` in the
 * unit tests; this run has no way to put one on the server.
 *
 * Guarded and photographed as [FeatureRun] describes.
 */
@RunWith(AndroidJUnit4::class)
class CustomFieldsTest {
    @Test
    fun customFieldsAreAddedShownChangedAndRemoved() =
        FeatureRun.on("custom-fields") {
            val label = "uitest-fields-${System.currentTimeMillis()}"

            step("Create a password with a custom field") {
                app.click(R.id.add_password_floatingactionbutton)
                app.waitForDialog()
                assertTrue(
                    "The create sheet never showed its fields.",
                    app.waitUntil { runCatching { app.fieldWithHint(app.string(R.string.label)) }.isSuccess },
                )
                app.type(app.fieldWithHint(app.string(R.string.label)), label)
                app.type(app.fieldWithHint(app.string(R.string.password)), SECRET)
                addField(PIN, typeName = null, value = FIRST_PIN)
                app.clickDescription(app.string(R.string.save_password))
                assertNotNull(
                    "The custom field never reached the stored entry.",
                    waitForStored(label) { fieldsOf(it.customFields) == listOf(text(FIRST_PIN)) },
                )
            }

            step("It is shown on the details, read-only") {
                assertTrue("The create sheet did not close.", app.waitUntil { app.dialogRoot() == null })
                openEntry(label)
                val pin = app.fieldWithHint(PIN)
                assertEquals(FIRST_PIN, pin.text.toString())
                assertTrue("The field can be typed into without the pencil.", !pin.isEnabled)
            }

            step("Change it and add a secret") {
                app.clickDescription(app.string(R.string.edit_password))
                app.type(app.fieldWithHint(PIN), SECOND_PIN)
                addField(RECOVERY, typeName = app.string(R.string.custom_field_type_secret), value = RECOVERY_CODE)
                assertTrue(
                    "A secret field is readable as it is typed.",
                    app.fieldWithHint(RECOVERY).transformationMethod is PasswordTransformationMethod ||
                        !storage.settings.value.hidePasswords,
                )
                app.clickDescription(app.string(R.string.edit_password))
                val expected = listOf(text(SECOND_PIN), CustomField(RECOVERY, CustomFields.TYPE_SECRET, RECOVERY_CODE))
                assertNotNull(
                    "The changed and the new field never reached the stored entry.",
                    waitForStored(label) { fieldsOf(it.customFields) == expected },
                )
            }

            step("Remove the first field") {
                if (app.dialogRoot() == null) openEntry(label)
                app.clickDescription(app.string(R.string.edit_password))
                assertTrue(
                    "The field has no remove button while editing.",
                    app.waitUntil { app.clickDescribedExactly(app.string(R.string.custom_field_remove, PIN)) },
                )
                app.clickDescription(app.string(R.string.edit_password))
                val expected = listOf(CustomField(RECOVERY, CustomFields.TYPE_SECRET, RECOVERY_CODE))
                assertNotNull(
                    "The removed field is still on the stored entry.",
                    waitForStored(label) { fieldsOf(it.customFields) == expected },
                )
            }

            step("Delete it") {
                if (app.dialogRoot() == null) openEntry(label)
                deleteOpenEntry(label)
            }
        }

    /** Adds a field through the button under the rows and its dialog, and types its value. */
    private fun FeatureRun.addField(name: String, typeName: String?, value: String) {
        app.clickOnAnyWindow(R.id.custom_field_add)
        assertTrue(
            "The dialog for a new field never opened.",
            app.waitUntil { app.findOnAnyWindow(R.id.custom_field_name) != null },
        )
        app.type(app.findOnAnyWindow(R.id.custom_field_name) as EditText, name)
        if (typeName != null) app.clickTextOnAnyWindow(typeName)
        app.clickButton(app.string(R.string.custom_field_add_confirm))
        assertTrue(
            "The new field never appeared among the rows.",
            app.waitUntil {
                app.findOnAnyWindow(R.id.custom_field_name) == null && runCatching { app.fieldWithHint(name) }.isSuccess
            },
        )
        app.type(app.fieldWithHint(name), value)
    }

    private fun fieldsOf(raw: String): List<CustomField>? = CustomFields.parse(raw)

    private fun text(value: String) = CustomField(PIN, CustomFields.TYPE_TEXT, value)

    private companion object {
        const val SECRET = "Ui-Test-Secret-1"
        const val PIN = "Card PIN"
        const val FIRST_PIN = "1234"
        const val SECOND_PIN = "9876"
        const val RECOVERY = "Recovery code"
        const val RECOVERY_CODE = "abcd-efgh"
    }
}
