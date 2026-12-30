package com.dominikdomotor.nextcloudpasswords.features.passwords

import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two ways into the search of the password list: a floating button with no title bar, which is how the app
 * starts out, and a title bar with the search in it, for those who switch the button off.
 */
@RunWith(AndroidJUnit4::class)
class FloatingSearchTest {
    @Test
    fun theSearchOpensFromTheButtonOrFromTheTitleBar() =
        FeatureRun.on("floating-search") {
            val before = storage.settings.value.floatingSearchButton
            try {
                storage.updateSettings { it.floatingSearchButton = true }

                step("The list has a search button and no title bar") {
                    assertTrue("The button is not there.", app.waitUntil { app.shown(R.id.search_password_floatingactionbutton) })
                    assertFalse("The title bar is still there.", app.shown(R.id.password_toolbar))
                    var listTop = -1
                    var fragmentTop = 0
                    app.act(R.id.recyclerview_passwords) { listTop = IntArray(2).also(it::getLocationInWindow)[1] }
                    app.act(R.id.fragment_passwords) { fragmentTop = IntArray(2).also(it::getLocationInWindow)[1] }
                    // The line that counts the passwords is all that may sit above the list.
                    var countHeight = 0
                    app.act(R.id.passwords_count) { countHeight = if (it.isShown) it.height else 0 }
                    assertEquals(
                        "The room the title bar took was not given to the list.",
                        fragmentTop + countHeight,
                        listTop,
                    )
                    var statusBar = 0
                    app.act(R.id.fragment_passwords) {
                        statusBar =
                            ViewCompat.getRootWindowInsets(it)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
                    }
                    assertTrue("The list runs under the status bar.", listTop >= statusBar)
                }

                step("The button opens the search field with the keyboard up") {
                    app.click(R.id.search_password_floatingactionbutton)
                    assertTrue("The search field did not open.", app.waitUntil { app.shown(R.id.password_search_input) })
                    assertTrue("The field does not have the cursor.", app.waitUntil { app.fieldOf(R.id.password_search_input).hasFocus() })
                    assertTrue("The keyboard did not come up.", app.waitUntil { keyboardShown() })
                    assertTrue("The button stayed while searching.", app.waitUntil { !app.shown(R.id.search_password_floatingactionbutton) })
                }

                step("Typing narrows the list") {
                    val all = storage.passwords.value
                    val wanted = all.first().label
                    app.type(app.fieldOf(R.id.password_search_input), wanted)
                    assertTrue(
                        "The list did not follow the search.",
                        app.waitUntil {
                            val rows = app.rowCount(R.id.recyclerview_passwords)
                            rows in 1..all.size && (all.size == 1 || rows < all.size || all.all { wanted in it.label })
                        },
                    )
                }

                step("Back closes the search and the button returns") {
                    app.pressBack()
                    if (app.shown(R.id.password_search_input)) app.pressBack()
                    assertTrue("The search stayed open.", app.waitUntil { !app.shown(R.id.password_search_input) })
                    assertTrue("The button did not come back.", app.waitUntil { app.shown(R.id.search_password_floatingactionbutton) })
                    assertFalse(app.shown(R.id.password_toolbar))
                    assertTrue(app.waitUntil { app.rowCount(R.id.recyclerview_passwords) == storage.passwords.value.size })
                }

                step("Switched off in the settings, the title bar has the search") {
                    app.switchTab(R.id.navigation_settings, R.id.settingsList)
                    app.click(R.id.floatingSearchSetting)
                    assertTrue("The switch was not stored.", app.waitUntil { !storage.settings.value.floatingSearchButton })
                    app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                    assertTrue("The title bar did not come back.", app.waitUntil { app.shown(R.id.password_toolbar) })
                    assertFalse("The button stayed.", app.shown(R.id.search_password_floatingactionbutton))
                    app.act(R.id.password_toolbar) { (it as Toolbar).menu.performIdentifierAction(R.id.search, 0) }
                    assertTrue("The title bar's search did not open.", app.waitUntil { app.shown(R.id.password_search_input) })
                    assertFalse(app.shown(R.id.password_toolbar))
                    app.pressBack()
                    if (app.shown(R.id.password_search_input)) app.pressBack()
                    assertTrue(app.waitUntil { app.shown(R.id.password_toolbar) && !app.shown(R.id.password_search_input) })
                    assertFalse("Closing the search brought the button back.", app.shown(R.id.search_password_floatingactionbutton))
                }
            } finally {
                storage.updateSettings { it.floatingSearchButton = before }
            }
        }

    private fun FeatureRun.keyboardShown(): Boolean {
        var shown = false
        app.act(R.id.fragment_passwords) { view: View ->
            shown = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return shown
    }
}
