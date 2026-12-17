package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.text.method.PasswordTransformationMethod
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.CustomField
import com.dominikdomotor.nextcloudpasswords.data.CustomFields
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.dominikdomotor.nextcloudpasswords.ui.PullToRefreshLayout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Custom fields against a real server: added while creating a password, shown on its details, changed, joined by
 * a second one and removed again.
 *
 * Checked against the entry the server sent back, like the other feature tests: a field only counts as saved once
 * the stored entry carries it. Part way through, a field of a type the app does not show is put on the entry
 * directly on the server, the way another client would keep something of its own there, and it has to still be
 * there, untouched and in its place, after every edit that follows.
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

            step("Another client keeps a field of its own on the entry") {
                assertTrue("The create sheet did not close.", app.waitUntil { app.dialogRoot() == null })
                val entry = waitForStored(label)!!
                val planted = CustomFields.serialize(listOf(text(FIRST_PIN), OTHER_CLIENTS))
                val result = runBlocking {
                    PasswordsApiClient(storage)
                        .call(
                            "password/update",
                            "PATCH",
                            mapOf(
                                "id" to entry.id,
                                "password" to entry.password,
                                "label" to entry.label,
                                "hash" to entry.hash,
                                "customFields" to planted,
                            ),
                        )
                }
                assertNull("The field could not be put on the server.", result.failureOrNull())
                sync { fieldsOf(waitForStored(label)!!.customFields) == listOf(text(FIRST_PIN), OTHER_CLIENTS) }
            }

            step("Only the app's own kind is shown on the details, read-only") {
                openEntry(label)
                assertTrue(
                    "The other client's field is shown.",
                    runCatching { app.fieldWithHint(OTHER_CLIENTS.label) }.isFailure,
                )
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
                val expected =
                    listOf(text(SECOND_PIN), OTHER_CLIENTS, CustomField(RECOVERY, CustomFields.TYPE_SECRET, RECOVERY_CODE))
                assertNotNull(
                    "The changed and the new field never reached the stored entry, or the other client's was lost.",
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
                val expected = listOf(OTHER_CLIENTS, CustomField(RECOVERY, CustomFields.TYPE_SECRET, RECOVERY_CODE))
                assertNotNull(
                    "The removed field is still on the stored entry, or the other client's was lost.",
                    waitForStored(label) { fieldsOf(it.customFields) == expected },
                )
                // And as the server has it, not only as the app remembers having sent it.
                sync { fieldsOf(waitForStored(label)!!.customFields) == expected }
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

    private fun FeatureRun.sync(done: () -> Boolean) {
        var finished = false
        repeat(SYNC_ATTEMPTS) {
            if (finished) return@repeat
            if (app.dialogRoot() != null) app.closeDialog()
            app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
            finished = app.waitUntil(SYNC_MILLIS) { done() }
        }
        assertTrue("The sync never brought what was expected.", finished)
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
        const val SYNC_ATTEMPTS = 3
        const val SYNC_MILLIS = 15_000L

        /** Shaped like what one Android client keeps its one-time-code secrets in. */
        val OTHER_CLIENTS = CustomField("client.ios.otp", "data", "{\"secret\":\"JBSWY3DP\"}")
    }
}
