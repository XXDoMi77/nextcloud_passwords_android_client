package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.view.ViewGroup
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.dominikdomotor.nextcloudpasswords.ui.PasswordListAdapter
import com.dominikdomotor.nextcloudpasswords.ui.PullToRefreshLayout
import com.google.android.material.chip.Chip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two views that hold more than a filter of the list: passwords by tag, and the server's trash with the way back
 * out of it.
 *
 * The app shows tags but does not make them, so the tag is put on the server directly, the way the web interface
 * would, and reaches the app through a sync.
 */
@RunWith(AndroidJUnit4::class)
class TagsAndTrashTest {
    @Test
    fun aTagNarrowsTheListAndTheTrashGivesBackOrDeletes() =
        FeatureRun.on("tags-and-trash") {
            val before = storage.settings.value
            val offeredBefore = before.passwordViews
            val rememberBefore = before.rememberPasswordView
            val stamp = System.currentTimeMillis()
            val label = "uitest-tagged-$stamp"
            val tagLabel = "uitest-tag-$stamp"
            val api = PasswordsApiClient(storage)
            var tagId = ""
            try {
                storage.updateSettings {
                    it.passwordViews = PasswordViews.OPTIONAL
                    it.rememberPasswordView = false
                }

                step("A password tagged on the server shows under Tags once synced") {
                    val created = createPassword(label, "tag.user", SECRET)
                    tagId = runBlocking {
                        var id = ""
                        val made =
                            api.request("tag/create", "POST", mapOf("label" to tagLabel, "color" to "#0082c9")) {
                                id = Regex("\"id\":\"([^\"]+)\"").find(it)?.groupValues?.get(1).orEmpty()
                            }
                        assertNull("The tag could not be made.", made.failureOrNull())
                        val tagged =
                            api.call(
                                "password/update",
                                "PATCH",
                                mapOf(
                                    "id" to created.id,
                                    "password" to created.password,
                                    "label" to created.label,
                                    "username" to created.username,
                                    "hash" to created.hash,
                                    "tags" to listOf(id),
                                ),
                            )
                        assertNull("The tag could not be put on the password.", tagged.failureOrNull())
                        id
                    }
                    sync { storage.tags.value.any { it.id == tagId } && stored(label)?.tags == listOf(tagId) }
                    tap(app, PasswordView.TAGS)
                    assertTrue("The tagged password is not under Tags.", app.waitUntil { label in rows(app) })
                    assertTrue("Something untagged is under Tags.", rows(app).all { name -> stored(name)?.tags?.isNotEmpty() == true })
                }

                step("Picking the tag narrows the list to it, and picking it again widens it") {
                    assertTrue("The tag has no chip.", app.waitUntil { tagLabel in tagChips(app).map { it.first } })
                    tapTag(app, tagLabel)
                    assertTrue("The list did not narrow.", app.waitUntil { rows(app) == listOf(label) })
                    assertEquals(listOf(tagLabel), tagChips(app).filter { it.second }.map { it.first })
                    tapTag(app, tagLabel)
                    assertTrue("The tag stayed picked.", app.waitUntil { tagChips(app).none { it.second } })
                    assertTrue(label in rows(app))
                }

                step("The row of tags is only there under Tags") {
                    tap(app, PasswordView.ALL)
                    assertTrue("The tags stayed.", app.waitUntil { !app.shown(R.id.password_tags_scroll) })
                    assertEquals(storage.passwords.value.size, app.rowCount(R.id.recyclerview_passwords))
                }

                step("A deleted password is in the trash, and nowhere else") {
                    openEntry(label)
                    deleteOpenEntry(label)
                    assertTrue(
                        "The deleted password did not reach the trash.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.trash.value.any { it.label == label } },
                    )
                    tap(app, PasswordView.TRASH)
                    assertTrue("It is not listed under Trash.", app.waitUntil { label in rows(app) })
                    assertEquals(storage.trash.value.map { it.label }, rows(app))
                }

                step("Tapping it offers to restore or to delete for good, and restoring brings it back") {
                    clickRow(app, label)
                    assertTrue("Nothing was asked.", app.waitUntil { app.shownButton(app.string(R.string.trash_restore)) })
                    assertTrue(app.shownButton(app.string(R.string.trash_delete_for_good)))
                    app.clickButton(app.string(R.string.trash_restore))
                    assertTrue(
                        "The password did not come back.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { stored(label) != null },
                    )
                    assertTrue("It is still in the trash.", app.waitUntil { storage.trash.value.none { it.label == label } })
                    assertEquals("The tag did not survive the trash.", listOf(tagId), stored(label)?.tags)
                }

                step("Deleted again and then for good, it is gone from both") {
                    tap(app, PasswordView.ALL)
                    assertTrue(app.waitUntil { label in rows(app) })
                    openEntry(label)
                    deleteOpenEntry(label)
                    assertTrue(app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.trash.value.any { it.label == label } })
                    tap(app, PasswordView.TRASH)
                    assertTrue(app.waitUntil { label in rows(app) })
                    clickRow(app, label)
                    assertTrue(app.waitUntil { app.shownButton(app.string(R.string.trash_delete_for_good)) })
                    app.clickButton(app.string(R.string.trash_delete_for_good))
                    assertTrue(
                        "It stayed in the trash.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.trash.value.none { it.label == label } },
                    )
                    sync { true }
                    assertFalse("It came back with the next sync.", storage.trash.value.any { it.label == label })
                    assertNull(stored(label))
                }
            } finally {
                if (tagId.isNotEmpty()) runBlocking { api.call("tag/delete", "DELETE", mapOf("id" to tagId)) }
                storage.updateSettings {
                    it.passwordViews = offeredBefore
                    it.rememberPasswordView = rememberBefore
                }
            }
        }

    private fun FeatureRun.stored(label: String) = storage.passwords.value.firstOrNull { it.label == label }

    /** Pulls on the list until [done], more than once if need be. */
    private fun FeatureRun.sync(done: () -> Boolean) {
        var finished = false
        repeat(SYNC_ATTEMPTS) {
            if (finished) return@repeat
            app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
            finished = app.waitUntil(SYNC_MILLIS) { done() }
        }
        assertTrue("The sync never brought what was expected.", finished)
    }

    private fun rows(app: AppDriver): List<String> {
        var labels = emptyList<String>()
        app.act(R.id.recyclerview_passwords) { list ->
            labels = ((list as RecyclerView).adapter as PasswordListAdapter).currentList.map { it.label }
        }
        return labels
    }

    private fun clickRow(app: AppDriver, label: String) =
        app.act(R.id.recyclerview_passwords) { list ->
            val position = ((list as RecyclerView).adapter as PasswordListAdapter).currentList.indexOfFirst { it.label == label }
            list.scrollToPosition(position)
            list.post { list.findViewHolderForAdapterPosition(position)?.itemView?.performClick() }
        }

    private fun tap(app: AppDriver, view: PasswordView) =
        app.act(R.id.password_views) { group -> (group as ViewGroup).children.first { it.tag == view }.performClick() }

    private fun tagChips(app: AppDriver): List<Pair<String, Boolean>> {
        var chips = emptyList<Pair<String, Boolean>>()
        app.act(R.id.password_tags) { group ->
            chips = (group as ViewGroup).children.map { (it as Chip).text.toString() to it.isChecked }.toList()
        }
        return chips
    }

    private fun tapTag(app: AppDriver, label: String) =
        app.act(R.id.password_tags) { group ->
            (group as ViewGroup).children.first { (it as Chip).text.toString() == label }.performClick()
        }

    private companion object {
        const val SECRET = "Tr4sh-and-T4gs!"
        const val SYNC_ATTEMPTS = 3
        const val SYNC_MILLIS = 15_000L
    }
}
