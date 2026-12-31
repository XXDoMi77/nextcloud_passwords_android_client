package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.pressButtonBeside
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tags made, renamed, recoloured and deleted from the place a password's tags are chosen.
 *
 * Each change is looked for on the server, which is where the web interface and the other clients find it.
 */
@RunWith(AndroidJUnit4::class)
class TagEditingTest {
    @Test
    fun aTagIsMadeChangedAndDeletedWhileChoosing() =
        FeatureRun.on("tag-editing") {
            val api = PasswordsApiClient(storage)
            val stamp = System.currentTimeMillis()
            val label = "uitest-tagedit-$stamp"
            val made = "uitest-made-$stamp"
            val renamed = "uitest-renamed-$stamp"
            try {
                step("A tag made while choosing is ticked, and on the password once saved") {
                    createPassword(label, "tag.editor", SECRET)
                    openEntry(label)
                    openPicker()
                    app.clickExactTextOnTop(app.string(R.string.tag_new))
                    fillIn(made, FIRST_COLOUR)
                    assertTrue(
                        "The server never had the new tag.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { onServer(api)[made] == FIRST_COLOUR },
                    )
                    assertTrue("The app does not know the new tag.", app.waitUntil { tagId(made) != null })
                    app.clickButton(app.string(R.string.save))
                    assertTrue(
                        "The password did not get the tag that was made for it.",
                        waitForStored(label) { it.tags == listOf(tagId(made)) } != null,
                    )
                }

                step("The pencil renames and recolours it, and the password keeps it") {
                    openPicker()
                    assertTrue("The tag has no pencil.", app.clickDescribedExactly(app.string(R.string.tag_edit_named, made)))
                    fillIn(renamed, SECOND_COLOUR)
                    assertTrue(
                        "The server never had the tag under its new name and colour.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) {
                            val tags = onServer(api)
                            tags[renamed] == SECOND_COLOUR && made !in tags
                        },
                    )
                    assertTrue("The app still shows the old name.", app.waitUntil { tagId(renamed) != null && tagId(made) == null })
                    assertEquals(listOf(tagId(renamed)), waitForStored(label)?.tags)
                }

                step("Deleting asks first, then takes the tag off the server and off the password") {
                    assertTrue("The renamed tag has no pencil.", app.clickDescribedExactly(app.string(R.string.tag_edit_named, renamed)))
                    val delete = app.string(R.string.tag_delete)
                    pressButtonBeside(nameField(), delete)
                    val question = app.string(R.string.tag_delete_question, renamed)
                    assertTrue("Deleting the tag did not ask first.", app.waitUntil { app.shownTextOnAnyWindow(question) })
                    assertTrue("The tag went before the answer.", renamed in onServer(api))
                    pressButtonBeside(checkNotNull(app.dialogRoot()), delete)
                    assertTrue(
                        "The server still has the tag.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { renamed !in onServer(api) },
                    )
                    assertTrue("The app still has the tag.", app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { tagId(renamed) == null })
                    app.clickButton(app.string(R.string.cancel))
                    assertTrue(
                        "The password still carries the deleted tag.",
                        waitForStored(label) { it.tags.isEmpty() } != null,
                    )
                }

                step("Delete the password") {
                    if (app.dialogRoot() == null) openEntry(label)
                    deleteOpenEntry(label)
                }
            } finally {
                storage.tags.value
                    .filter { it.label == made || it.label == renamed }
                    .forEach { tag -> repeat(2) { runBlocking { api.call("tag/delete", "DELETE", mapOf("id" to tag.id)) } } }
            }
        }

    private fun FeatureRun.tagId(label: String): String? = storage.tags.value.firstOrNull { it.label == label }?.id

    private fun FeatureRun.openPicker() {
        val field = app.fieldWithHint(app.string(R.string.password_view_tags))
        AppDriver.onMain { field.performClick() }
        val add = app.string(R.string.tag_new)
        assertTrue("The tag picker never opened, or offers no new tag.", app.waitUntil { app.shownButton(add) })
    }

    private fun FeatureRun.nameField(): EditText {
        assertTrue("The tag's own dialog never opened.", app.waitUntil { app.findOnAnyWindow(R.id.custom_field_name) != null })
        return app.findOnAnyWindow(R.id.custom_field_name) as EditText
    }

    /** Names and colours the tag in the dialog that is up, and saves it. */
    private fun FeatureRun.fillIn(name: String, colour: String) {
        val field = nameField()
        app.type(field, name)
        assertTrue("The colour $colour is not offered.", app.clickDescribedExactly(colour))
        pressButtonBeside(field, app.string(R.string.save))
        assertTrue("The tag's dialog stayed open.", app.waitUntil { app.findOnAnyWindow(R.id.custom_field_name) == null })
    }

    /** The server's tags that are not in its trash: label to colour. */
    private fun onServer(api: PasswordsApiClient): Map<String, String> = runBlocking {
        var tags = emptyMap<String, String>()
        api.request("tag/list", "POST", emptyMap<String, String>()) { body ->
            tags =
                com.google.gson.JsonParser.parseString(body)
                    .asJsonArray
                    .map { it.asJsonObject }
                    .filterNot { it.get("trashed")?.asBoolean == true }
                    .associate { it.get("label").asString to it.get("color").asString.lowercase() }
        }
        tags
    }

    private companion object {
        const val SECRET = "Ui-Test-Secret-1"
        const val FIRST_COLOUR = "#46ba61"
        const val SECOND_COLOUR = "#e9a800"
    }
}
