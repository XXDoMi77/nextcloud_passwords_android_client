package com.dominikdomotor.nextcloudpasswords.features.settings

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The settings that are not switches: the three number selectors, and clearing the offline storage.
 *
 * Each selector is stepped up and back down, and the stored value is what is checked. Clearing the offline storage
 * has to empty the list on the device, and going back to the list has to fetch it again, since an empty list with
 * nothing to fill it is the state a user cannot get out of.
 *
 * The theme and accent colour are not here: changing them restarts the screen, and the theme tour covers them.
 */
@RunWith(AndroidJUnit4::class)
class SettingsValuesTest {
    private class Selector(val name: String, val add: Int, val remove: Int, val read: (Settings) -> Int)

    private val selectors =
        listOf(
            Selector("Password length", R.id.passwordLengthSettingAdd, R.id.passwordLengthSettingRemove) {
                it.passwordLength
            },
            Selector("Number of symbols", R.id.includeSymbolsSettingAdd, R.id.includeSymbolsSettingRemove) {
                it.includedSymbolsQuantity
            },
            Selector("Clipboard seconds", R.id.clipboardSecondsSettingAdd, R.id.clipboardSecondsSettingRemove) {
                it.clipboardClearSeconds
            },
        )

    @Test
    fun numbersStepAndTheOfflineStorageClearsAndRefills() =
        FeatureRun.on("settings-values") {
            step("Open the settings") { app.switchTab(R.id.navigation_settings, R.id.logoutSetting) }

            selectors.forEach { selector ->
                step("${selector.name} goes up and back down") {
                    val before = selector.read(storage.settings.value)
                    app.click(selector.add)
                    assertTrue(
                        "${selector.name} did not go up.",
                        app.waitUntil { selector.read(storage.settings.value) == before + 1 },
                    )
                    app.click(selector.remove)
                    assertTrue(
                        "${selector.name} did not come back down.",
                        app.waitUntil { selector.read(storage.settings.value) == before },
                    )
                }
            }

            step("Clear the offline storage") {
                app.click(R.id.clearOfflinePasswordCacheSetting)
                assertTrue("Clearing did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.clear)) })
                app.clickButton(app.string(R.string.clear))
                assertTrue(
                    "Passwords are still stored after clearing the offline storage.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.passwords.value.isEmpty() },
                )
            }

            step("The list fills again from the server") {
                app.switchTab(R.id.navigation_passwords, R.id.fragment_passwords)
                assertTrue(
                    "Going back to the list did not fetch the passwords again.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.passwords.value.isNotEmpty() },
                )
                assertTrue("The list never showed its rows again.", app.waitForRows())
            }
        }
}
