package com.dominikdomotor.nextcloudpasswords.features.settings

import android.view.View
import androidx.appcompat.widget.SwitchCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flips every on/off setting from its row and checks that the stored setting followed, then flips it back.
 *
 * A switch that draws itself checked without storing anything looks exactly like one that works, until the app is
 * restarted. So each row is pressed the way a finger presses it - on the row, not on the switch - and the check is on
 * the settings the rest of the app reads.
 *
 * Nothing here reaches the server and every setting is left as it was found, so this runs on any signed-in account.
 * The text tint is not in the list: changing it repaints the app, which `ThemeTourTest` covers.
 */
@RunWith(AndroidJUnit4::class)
class SettingsSwitchesTest {
    private lateinit var storage: StorageManager

    private class Toggle(val name: String, val switchId: Int, val read: (Settings) -> Boolean)

    private val toggles =
        listOf(
            Toggle("inline autofill suggestions", R.id.inlineAutofillSuggestionsSettingSwitch) {
                it.inlineAutofillSuggestions
            },
            Toggle("manual autofill fallback", R.id.manualAutofillFallbackSettingSwitch) { it.autofillManualFallback },
            Toggle("match related addresses", R.id.relatedSitesAutofillSettingSwitch) { it.autofillMatchRelatedSites },
            Toggle("expand the bottom sheet", R.id.expandBottomSheetSettingSwitch) { it.expandBottomSheet },
            Toggle("floating search button", R.id.floatingSearchSettingSwitch) { it.floatingSearchButton },
            Toggle("animate search results", R.id.animateSearchResultsSettingSwitch) { it.animateSearchResults },
            Toggle("exclude similar characters", R.id.excludeSimilarCharactersSettingSwitch) {
                it.excludeSimilarCharacters
            },
            Toggle("hide passwords", R.id.hidePasswordsSettingSwitch) { it.hidePasswords },
            Toggle("allow screenshots", R.id.allowScreenshotsSettingSwitch) { it.allowScreenshots },
            Toggle("clear the clipboard", R.id.clearClipboardSettingSwitch) { it.clearClipboard },
        )

    @Test
    fun everySwitchStoresWhatItShows() {
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            scenario.onActivity { storage = it.storageManager }
            val app = AppDriver(scenario)
            assertTrue("The app is not signed in, or the list never loaded.", app.waitForRows())
            app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)

            for (toggle in toggles) {
                val before = toggle.read(storage.settings.value)
                assertEquals("'${toggle.name}' does not show its stored value.", before, shown(app, toggle))

                pressRow(app, toggle)
                assertTrue(
                    "'${toggle.name}' was pressed and the stored setting did not change.",
                    app.waitUntil { toggle.read(storage.settings.value) == !before },
                )
                assertTrue(
                    "'${toggle.name}' stored its new value and does not show it.",
                    app.waitUntil { shown(app, toggle) == !before },
                )

                pressRow(app, toggle)
                assertTrue(
                    "'${toggle.name}' did not go back to what it was.",
                    app.waitUntil { toggle.read(storage.settings.value) == before && shown(app, toggle) == before },
                )
            }
        }
    }

    private fun shown(app: AppDriver, toggle: Toggle): Boolean {
        var checked = false
        app.act(toggle.switchId) { checked = (it as SwitchCompat).isChecked }
        return checked
    }

    /** Presses the row the switch sits in, which is where a finger lands. */
    private fun pressRow(app: AppDriver, toggle: Toggle) =
        app.act(toggle.switchId) { switch ->
            val row = checkNotNull(switch.parent as? View) { "'${toggle.name}' has no row" }
            assertTrue("The '${toggle.name}' row does not answer to a press.", row.performClick())
        }
}
