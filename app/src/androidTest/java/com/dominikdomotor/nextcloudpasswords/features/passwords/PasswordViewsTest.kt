package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.google.android.material.chip.Chip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The row of views on the password list - all, favourites, shared either way, weak - and the settings that decide
 * which of them are offered, which one the list opens on, and whether the row sits at the top or the bottom.
 *
 * What each view should hold is worked out from the stored passwords by the same rule the unit tests pin down; what
 * is checked here is that the list on screen follows the chip, and that the settings dialog reaches the list.
 */
@RunWith(AndroidJUnit4::class)
class PasswordViewsTest {
    @Test
    fun theListFollowsTheChosenViewAndTheSettings() =
        FeatureRun.on("password-views") {
            val before = storage.settings.value
            val offeredBefore = before.passwordViews
            val startBefore = before.defaultPasswordView
            val atTopBefore = before.passwordViewsAtTop
            val rememberBefore = before.rememberPasswordView
            val lastBefore = before.lastPasswordView
            val label = "uitest-view-${System.currentTimeMillis()}"
            try {
                storage.updateSettings {
                    it.passwordViews = PasswordViews.OPTIONAL
                    it.defaultPasswordView = PasswordView.ALL
                    it.passwordViewsAtTop = false
                    it.rememberPasswordView = false
                }

                step("The row offers every view, at the bottom, and starts on all") {
                    assertTrue("The row of views is not there.", app.waitUntil { chips(app).size == PasswordView.entries.size })
                    assertEquals(PasswordView.entries.toList(), chips(app).map { it.first })
                    assertEquals(PasswordView.ALL, checked(app))
                    assertEquals(R.id.password_views_bottom, rowPlace(app))
                    assertEquals(storage.passwords.value.size, app.rowCount(R.id.recyclerview_passwords))
                }

                step("A new favourite shows under Favourites, and only favourites do") {
                    createPassword(label, "view.user", SECRET)
                    openEntry(label)
                    app.clickOnAnyWindow(R.id.imageButtonStar)
                    assertNotNull("The star never reached the stored entry.", waitForStored(label) { it.favorite })
                    app.closeDialog()
                    tap(app, PasswordView.FAVORITES)
                    assertTrue("The list did not follow the chip.", app.waitUntil { rows(app) == expected(PasswordView.FAVORITES) })
                    assertTrue(label in rows(app))
                    assertEquals(PasswordView.FAVORITES, checked(app))
                }

                step("Each other view shows what belongs in it, or says that nothing does") {
                    for (view in listOf(PasswordView.SHARED_WITH_ME, PasswordView.SHARED_BY_ME, PasswordView.WEAK)) {
                        tap(app, view)
                        assertTrue("The list did not follow $view.", app.waitUntil { rows(app) == expected(view) })
                        assertEquals(
                            "The empty note is wrong for $view.",
                            expected(view).isEmpty(),
                            app.shown(R.id.passwords_view_empty),
                        )
                    }
                    tap(app, PasswordView.ALL)
                    assertTrue(app.waitUntil { rows(app).size == storage.passwords.value.size })
                    assertFalse(app.shown(R.id.passwords_view_empty))
                }

                step("The settings take Weak away, start on Favourites and move the row to the top") {
                    app.switchTab(R.id.navigation_settings, R.id.settingsList)
                    app.click(R.id.passwordViewsSetting)
                    assertTrue("The dialog did not open.", app.waitUntil { app.dialogRoot() != null })
                    press<CheckBox>(app, app.string(R.string.password_view_weak))
                    press<RadioButton>(app, app.string(R.string.password_view_favorites))
                    press<RadioButton>(app, app.string(R.string.password_views_position_top))
                    app.clickButton(app.string(R.string.save))
                    assertTrue(
                        "The choice was not stored.",
                        app.waitUntil {
                            val now = storage.settings.value
                            PasswordView.WEAK !in now.passwordViews &&
                                now.defaultPasswordView == PasswordView.FAVORITES &&
                                now.passwordViewsAtTop
                        },
                    )
                    assertTrue(
                        "The settings row does not say what was chosen.",
                        app.waitUntil { summary(app).contains(app.string(R.string.password_view_favorites)) },
                    )
                }

                step("The list has the row on top, without Weak") {
                    app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                    assertTrue(app.waitUntil { chips(app).size == PasswordView.entries.size - 1 })
                    assertFalse(PasswordView.WEAK in chips(app).map { it.first })
                    assertEquals(R.id.password_views_top, rowPlace(app))
                }

                step("Told to start where it was left, the list remembers the view picked") {
                    app.switchTab(R.id.navigation_settings, R.id.settingsList)
                    app.click(R.id.passwordViewsSetting)
                    assertTrue("The dialog did not open.", app.waitUntil { app.dialogRoot() != null })
                    press<RadioButton>(app, app.string(R.string.password_views_start_last))
                    app.clickButton(app.string(R.string.save))
                    assertTrue("The choice was not stored.", app.waitUntil { storage.settings.value.rememberPasswordView })
                    assertEquals(
                        "The view to start on otherwise was lost.",
                        PasswordView.FAVORITES,
                        storage.settings.value.defaultPasswordView,
                    )
                    app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                    tap(app, PasswordView.SHARED_BY_ME)
                    assertTrue(
                        "The view picked was not remembered.",
                        app.waitUntil { storage.settings.value.lastPasswordView == PasswordView.SHARED_BY_ME },
                    )
                }

                step("With no view offered there is no row") {
                    storage.updateSettings { it.passwordViews = emptyList() }
                    assertTrue("The row stayed.", app.waitUntil { !app.shown(R.id.password_views_scroll) })
                    assertTrue(app.waitUntil { rows(app).size == storage.passwords.value.size })
                    storage.updateSettings { it.passwordViews = PasswordViews.OPTIONAL }
                    assertTrue("The row did not come back.", app.waitUntil { app.shown(R.id.password_views_scroll) })
                }

                step("Delete the entry") {
                    tap(app, PasswordView.ALL)
                    openEntry(label)
                    deleteOpenEntry(label)
                    // Deleting it meant going back to all; this is the view the list is then left on.
                    tap(app, PasswordView.SHARED_BY_ME)
                    assertTrue(app.waitUntil { storage.settings.value.lastPasswordView == PasswordView.SHARED_BY_ME })
                }

                // Last, because they open the app a second time over the one the steps above drive.
                step("Opened afresh, the list starts where it was left") { assertStartsOn(PasswordView.SHARED_BY_ME) }

                step("Told to start on Favourites again, it does") {
                    storage.updateSettings { it.rememberPasswordView = false }
                    assertStartsOn(PasswordView.FAVORITES)
                }
            } finally {
                storage.updateSettings {
                    it.passwordViews = offeredBefore
                    it.defaultPasswordView = startBefore
                    it.passwordViewsAtTop = atTopBefore
                    it.rememberPasswordView = rememberBefore
                    it.lastPasswordView = lastBefore
                }
            }
        }

    private fun FeatureRun.assertStartsOn(view: PasswordView) {
        ActivityScenario.launch(OverviewActivity::class.java).use { fresh ->
            val second = AppDriver(fresh)
            assertTrue("The list did not start on $view.", second.waitUntil { checked(second) == view })
            assertTrue("The list does not show $view.", second.waitUntil { rows(second) == expected(view) })
        }
    }

    private fun FeatureRun.expected(view: PasswordView): List<String> =
        PasswordViews.filter(storage.passwords.value, view).map { it.label }

    /** The labels in the list, top to bottom, as the adapter holds them. */
    private fun rows(app: AppDriver): List<String> {
        var labels = emptyList<String>()
        app.act(R.id.recyclerview_passwords) { list ->
            val adapter = (list as androidx.recyclerview.widget.RecyclerView).adapter
            labels =
                (adapter as com.dominikdomotor.nextcloudpasswords.ui.PasswordListAdapter).currentList.map { it.label }
        }
        return labels
    }

    private fun chips(app: AppDriver): List<Pair<PasswordView, Boolean>> {
        var chips = emptyList<Pair<PasswordView, Boolean>>()
        app.act(R.id.password_views) { group ->
            chips = (group as ViewGroup).children.map { (it.tag as PasswordView) to (it as Chip).isChecked }.toList()
        }
        return chips
    }

    private fun checked(app: AppDriver): PasswordView? = chips(app).singleOrNull { it.second }?.first

    private fun tap(app: AppDriver, view: PasswordView) =
        app.act(R.id.password_views) { group -> (group as ViewGroup).children.first { it.tag == view }.performClick() }

    private fun rowPlace(app: AppDriver): Int {
        var place = View.NO_ID
        app.act(R.id.password_views_scroll) { place = (it.parent.parent as View).id }
        return place
    }

    private fun summary(app: AppDriver): String {
        var text = ""
        app.act(R.id.passwordViewsSettingDescription) { text = (it as TextView).text.toString() }
        return text
    }

    /** Presses the control of kind [T] that carries [text] in the open dialog; a view's name is on two of them. */
    private inline fun <reified T : View> press(app: AppDriver, text: String) =
        AppDriver.onMain {
            val root = checkNotNull(app.dialogRoot()) { "no dialog" }
            val all = generateSequence(listOf(root)) { level ->
                    level.flatMap { (it as? ViewGroup)?.children?.toList().orEmpty() }.takeIf { it.isNotEmpty() }
                }
                .flatten()
            checkNotNull(all.filterIsInstance<T>().firstOrNull { (it as TextView).text.toString() == text }) {
                    "no ${T::class.simpleName} reading $text"
                }
                .performClick()
        }

    private companion object {
        const val SECRET = "Vi3w-Test-Secret-91"
    }
}
