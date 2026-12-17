package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import androidx.core.view.children
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.dominikdomotor.nextcloudpasswords.ui.PullToRefreshLayout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tags on a single password: chosen while creating it, swapped on its details, and all taken off again.
 *
 * Each change is checked by asking the server which tags the password carries, not by what the app stored: the app
 * updates its own copy the moment the request succeeds, so only the server can say the request meant what was
 * intended. Taking the last tag off is the case that matters most, because the server reads an empty list as "leave
 * the tags alone" and the app has to say it another way.
 *
 * The app does not make tags, so two are put on the server directly and removed at the end.
 */
@RunWith(AndroidJUnit4::class)
class TagsOnEntryTest {
    @Test
    fun tagsAreChosenSwappedAndCleared() =
        FeatureRun.on("tags-on-entry") {
            val stamp = System.currentTimeMillis()
            val label = "uitest-tags-$stamp"
            val first = "uitest-a-$stamp"
            val second = "uitest-b-$stamp"
            val api = PasswordsApiClient(storage)
            val made = mutableMapOf<String, String>()
            try {
                step("Two tags made on the server reach the app") {
                    listOf(first to "#d93025", second to "#188038").forEach { (name, color) ->
                        made[name] = runBlocking {
                            var id = ""
                            val result =
                                api.request("tag/create", "POST", mapOf("label" to name, "color" to color)) {
                                    id = Regex("\"id\":\"([^\"]+)\"").find(it)?.groupValues?.get(1).orEmpty()
                                }
                            assertNull("The tag '$name' could not be made.", result.failureOrNull())
                            id
                        }
                    }
                    sync { storage.tags.value.map { it.id }.containsAll(made.values) }
                }

                val id =
                    step("Create a password with the first tag") {
                        app.click(R.id.add_password_floatingactionbutton)
                        app.waitForDialog()
                        assertTrue(
                            "The create sheet never showed its fields.",
                            app.waitUntil { runCatching { app.fieldWithHint(app.string(R.string.label)) }.isSuccess },
                        )
                        app.type(app.fieldWithHint(app.string(R.string.label)), label)
                        app.type(app.fieldWithHint(app.string(R.string.password)), SECRET)
                        choose(tick = listOf(first))
                        app.clickDescription(app.string(R.string.toggle_favorite))
                        app.clickDescription(app.string(R.string.save_password))
                        val created = waitForStored(label) { it.id.isNotEmpty() && it.tags == listOf(made.getValue(first)) }
                        assertTrue("The new password never came back carrying the tag.", created != null)
                        assertTrue("The star given while creating did not reach the server.", created!!.favorite)
                        assertEquals(listOf(made.getValue(first)), serverTags(api, created!!.id))
                        created.id
                    }

                step("Swap the tag on the details") {
                    assertTrue("The create sheet did not close.", app.waitUntil { app.dialogRoot() == null })
                    openEntry(label)
                    assertEquals(first, app.fieldWithHint(app.string(R.string.password_view_tags)).text.toString())
                    assertTrue("The details do not say when the entry was made.", app.findOnAnyWindow(R.id.password_dates) != null)
                    choose(tick = listOf(first, second))
                    assertTrue(
                        "The server never had the second tag alone on the password.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { serverTags(api, id) == listOf(made.getValue(second)) },
                    )
                    assertEquals(second, app.fieldWithHint(app.string(R.string.password_view_tags)).text.toString())
                }

                step("Take the last tag off") {
                    choose(tick = listOf(second))
                    assertTrue(
                        "The server still has a tag on the password.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { serverTags(api, id).isEmpty() },
                    )
                    assertEquals(
                        app.string(R.string.tags_none),
                        app.fieldWithHint(app.string(R.string.password_view_tags)).text.toString(),
                    )
                }

                step("An edit afterwards leaves the tags alone") {
                    choose(tick = listOf(first))
                    assertTrue(app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { serverTags(api, id) == listOf(made.getValue(first)) })
                    app.clickDescription(app.string(R.string.edit_password))
                    app.type(app.fieldWithHint(app.string(R.string.username)), "tagged.user")
                    app.clickDescription(app.string(R.string.edit_password))
                    assertTrue(
                        "The edited username never reached the stored entry.",
                        waitForStored(label) { it.username == "tagged.user" } != null,
                    )
                    assertEquals(listOf(made.getValue(first)), serverTags(api, id))
                    assertEquals(listOf(made.getValue(first)), waitForStored(label)?.tags)
                }

                step("Delete it") {
                    if (app.dialogRoot() == null) openEntry(label)
                    deleteOpenEntry(label)
                }
            } finally {
                made.values.filter { it.isNotEmpty() }.forEach { runBlocking { api.call("tag/delete", "DELETE", mapOf("id" to it)) } }
            }
        }

    /**
     * Opens the tag picker from the sheet that is up, flips the boxes named in [tick], and saves.
     *
     * The boxes are looked for in the picker's own window. By their text alone the first match can be the tags
     * field underneath, which shows the same names, and a click there opens a second picker.
     */
    private fun FeatureRun.choose(tick: List<String>) {
        val field = app.fieldWithHint(app.string(R.string.password_view_tags))
        AppDriver.onMain { field.performClick() }
        assertTrue("The tag picker never opened.", app.waitUntil { boxes().isNotEmpty() })
        AppDriver.onMain { boxes().filter { it.text.toString() in tick }.forEach { it.performClick() } }
        app.clickButton(app.string(R.string.save))
        assertTrue("The tag picker stayed open.", app.waitUntil { boxes().isEmpty() })
    }

    private fun FeatureRun.boxes(): List<CheckBox> {
        var found = emptyList<CheckBox>()
        AppDriver.onMain { found = app.dialogRoot()?.let(::checkBoxesIn).orEmpty() }
        return found
    }

    private fun checkBoxesIn(view: View): List<CheckBox> =
        when (view) {
            is CheckBox -> listOf(view)
            is ViewGroup -> view.children.flatMap(::checkBoxesIn).toList()
            else -> emptyList()
        }

    /** The ids of the tags the server has on the password, asked for directly. */
    private fun serverTags(api: PasswordsApiClient, id: String): List<String> = runBlocking {
        var tags = emptyList<String>()
        api.request("password/show", "POST", mapOf("id" to id, "details" to "model+tag-ids")) { body ->
            val list = Regex("\"tags\":\\[([^\\]]*)\\]").find(body)?.groupValues?.get(1).orEmpty()
            tags = Regex("\"([^\"]+)\"").findAll(list).map { it.groupValues[1] }.toList()
        }
        tags
    }

    private fun FeatureRun.sync(done: () -> Boolean) {
        var finished = false
        repeat(SYNC_ATTEMPTS) {
            if (finished) return@repeat
            app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
            finished = app.waitUntil(SYNC_MILLIS) { done() }
        }
        assertTrue("The sync never brought what was expected.", finished)
    }

    private companion object {
        const val SECRET = "Ui-Test-Secret-1"
        const val SYNC_ATTEMPTS = 3
        const val SYNC_MILLIS = 15_000L
    }
}
