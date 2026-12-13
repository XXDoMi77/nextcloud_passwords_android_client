package com.dominikdomotor.nextcloudpasswords.features.settings

import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.fragments.settings.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The search field above the settings: what it finds, what it hides, and that clearing it puts everything back.
 *
 * The words searched for are taken from the app's own strings rather than written here, so the test asks the same
 * question in whatever language the device is set to.
 */
@RunWith(AndroidJUnit4::class)
class SettingsSearchTest {
    @Test
    fun searchFindsRowsByTitleDescriptionAndKeyword() =
        FeatureRun.on("settings-search") {
            step("Open the settings") { app.switchTab(R.id.navigation_settings, R.id.logoutSetting) }

            val rows = listOf(R.id.hidePasswordsSetting, R.id.appearanceSetting, R.id.logoutSetting, R.id.chromeAutofillSetting, R.id.autofillInspectorSetting)
            val before = rows.associateWith { visibilityOf(it) }

            step("The search button becomes a field pinned above the list") {
                assertFalse("The search field is there before it was asked for.", app.shown(R.id.settingsSearchLayout))
                app.click(R.id.settingsSearchButton)
                assertTrue(
                    "Pressing the button did not bring up the field.",
                    app.waitUntil { app.shown(R.id.settingsSearchLayout) && !app.shown(R.id.settingsSearchButton) },
                )
                var focused = false
                app.act(R.id.settingsSearch) { focused = it.hasFocus() }
                assertTrue("The field is up and cannot be typed into without another tap.", focused)
            }

            step("A word from a title finds its row and hides the others") {
                search(longestWordOf(R.string.hide_passwords))
                assertTrue("The row was not found by its title.", app.waitUntil { app.shown(R.id.hidePasswordsSetting) && !app.shown(R.id.logoutSetting) })
                assertTrue("The heading of the row that was found is hidden.", app.shown(R.id.securityTitle))
                assertFalse("A heading with no row left under it is still showing.", app.shown(R.id.dataAndAccountTitle))
            }

            step("A word from a description finds its row") {
                search(longestWordOf(R.string.hide_passwords_description))
                assertTrue("The row was not found by its description.", app.waitUntil { app.shown(R.id.hidePasswordsSetting) })
            }

            step("A keyword that is not on the screen finds its row") {
                search(app.string(R.string.settings_keywords_appearance).substringBefore(' '))
                assertTrue("The theme row was not found by a keyword.", app.waitUntil { app.shown(R.id.appearanceSetting) && !app.shown(R.id.hidePasswordsSetting) })
            }

            step("Capitals and the order of two words do not matter") {
                val words = app.string(R.string.hide_passwords).split(' ').filter { it.isNotBlank() }
                search(words.reversed().joinToString("  ") { it.uppercase() })
                assertTrue("Two words in another order did not find the row.", app.waitUntil { app.shown(R.id.hidePasswordsSetting) })
            }

            step("A found row still works") {
                search(longestWordOf(R.string.hide_passwords))
                app.waitUntil { app.shown(R.id.hidePasswordsSetting) }
                val was = storage.settings.value.hidePasswords
                app.click(R.id.hidePasswordsSetting)
                assertTrue("The row found by searching did not answer to a press.", app.waitUntil { storage.settings.value.hidePasswords == !was })
                app.click(R.id.hidePasswordsSetting)
                assertTrue("The setting did not go back.", app.waitUntil { storage.settings.value.hidePasswords == was })
            }

            step("Nothing matching says so") {
                search("zzqxv")
                assertTrue("No message for a search without a match.", app.waitUntil { app.shown(R.id.settingsSearchEmpty) })
                var message = ""
                app.act(R.id.settingsSearchEmpty) { message = (it as TextView).text.toString() }
                assertTrue("The message does not name what was searched for: '$message'", "zzqxv" in message)
                assertFalse("A row is showing for a search without a match.", app.shown(R.id.logoutSetting))
            }

            step("Clearing the search brings every row back as it was") {
                search("")
                assertTrue("The rows did not come back.", app.waitUntil { app.shown(R.id.logoutSetting) && app.shown(R.id.hidePasswordsSetting) })
                assertFalse("The no-match message stayed.", app.shown(R.id.settingsSearchEmpty))
                assertEquals("A row the screen keeps hidden was changed by searching.", before, rows.associateWith { visibilityOf(it) })
            }

            step("Back leaves the search and puts the button back") {
                search(longestWordOf(R.string.hide_passwords))
                app.waitUntil { !app.shown(R.id.logoutSetting) }
                app.scenario.onActivity { (it as androidx.activity.ComponentActivity).onBackPressedDispatcher.onBackPressed() }
                assertTrue(
                    "Back did not close the search.",
                    app.waitUntil { app.shown(R.id.settingsSearchButton) && !app.shown(R.id.settingsSearchLayout) },
                )
                assertTrue("The rows stayed filtered after the search was closed.", app.shown(R.id.logoutSetting))
                assertEquals("The search kept its text for next time.", "", app.fieldOf(R.id.settingsSearch).text.toString())
                assertTrue("Back left the settings as well as the search.", app.shown(R.id.settingsList))
            }
        }

    private fun FeatureRun.search(text: String) = app.type(app.fieldOf(R.id.settingsSearch), text)

    private fun FeatureRun.visibilityOf(id: Int): Int {
        var visibility = View.GONE
        app.act(id) { visibility = it.visibility }
        return visibility
    }

    /** The longest word of a string, which is the one least likely to be in another row as well. */
    private fun FeatureRun.longestWordOf(id: Int): String =
        SettingsSearch.wordsOf(app.string(id)).maxBy { it.length }.trim('.', ',', '\'')
}
