package com.dominikdomotor.nextcloudpasswords.features.settings

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import android.content.res.Configuration
import android.graphics.Color
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.capture.ScreenCamera
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Changes the theme mode and the accent colour through their dialogs in the settings, and puts both back.
 *
 * Each change restarts the screen, so each is checked twice: the stored setting, and the screen that came back -
 * that it is dark or light as asked, and that the palette it was painted from is seeded with the colour typed.
 * What every screen then looks like in every mode is the theme tour's business, not this test's.
 */
@RunWith(AndroidJUnit4::class)
class AppearanceTest {
    @Test
    fun theModeAndAccentColourAreChangedAndRestored() =
        FeatureRun.on("appearance") {
            val before = storage.settings.value.let { Triple(it.themeMode, it.themeSeedSource, it.accentColorOverride) }
            val newMode = if (before.first == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
            var screen = app
            var shot = 0

            // The screen restarts after each change; this waits for that and hands back a driver for the new one.
            fun restarted(name: String): AppDriver {
                assertTrue("The screen did not restart for: $name.", screen.waitUntil { screen.restarted() })
                return AppDriver(app.scenario).also {
                    assertTrue("The settings did not come back for: $name.", it.waitUntil { it.shown(R.id.appearanceSetting) })
                    ScreenCamera(shots, it).shoot("%02d-%s".format(++shot, name))
                }
            }

            fun pickMode(mode: ThemeMode) {
                screen.click(R.id.appearanceSetting)
                val label = screen.string(labelFor(mode))
                // The dialog first: the language row behind it can read the same as a mode does.
                screen.waitForDialog()
                assertTrue("The theme dialog never opened.", screen.waitUntil { runCatching { screen.clickExactTextOnTop(label) }.isSuccess })
                screen.clickButton(screen.string(R.string.save))
                assertTrue("The mode was not stored.", screen.waitUntil { storage.settings.value.themeMode == mode })
            }

            fun isDark(driver: AppDriver): Boolean {
                var night = 0
                driver.scenario.onActivity { night = it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK }
                return night == Configuration.UI_MODE_NIGHT_YES
            }

            try {
                screen.switchTab(R.id.navigation_settings, R.id.logoutSetting)

                pickMode(newMode)
                screen = restarted("mode-${newMode.name.lowercase()}")
                assertEquals("The screen did not come back in the mode chosen.", newMode == ThemeMode.DARK, isDark(screen))

                screen.click(R.id.accentColourSetting)
                assertTrue("The colour picker never opened.", screen.waitUntil { screen.findOnAnyWindow(R.id.accent_hex) != null })
                screen.type(screen.findOnAnyWindow(R.id.accent_hex) as EditText, ACCENT)
                screen.clickButton(screen.string(R.string.save))
                assertTrue(
                    "The accent colour was not stored.",
                    screen.waitUntil { storage.settings.value.accentColorOverride.equals(ACCENT, ignoreCase = true) },
                )
                assertEquals(ThemeSeedSource.CUSTOM, storage.settings.value.themeSeedSource)
                screen = restarted("accent-custom")
                assertEquals(
                    "The palette is not seeded with the colour chosen.",
                    Color.parseColor(ACCENT),
                    ThemeCache.read(ApplicationProvider.getApplicationContext()).seed,
                )

                // Back through the same dialogs: the reset button for the colour, the old mode for the mode.
                screen.click(R.id.accentColourSetting)
                assertTrue("The colour picker never reopened.", screen.waitUntil { screen.findOnAnyWindow(R.id.accent_hex) != null })
                // An icon, so it is found by what a screen reader would call it.
                assertTrue(
                    "The colour picker has no reset button.",
                    screen.waitUntil { screen.clickDescribedExactly(screen.string(R.string.reset_to_default)) },
                )
                screen.clickButton(screen.string(R.string.save))
                assertTrue(
                    "Resetting did not hand the colour back to the server.",
                    screen.waitUntil { storage.settings.value.accentColorOverride.isEmpty() },
                )
                assertEquals(ThemeSeedSource.SERVER, storage.settings.value.themeSeedSource)
                screen = restarted("accent-reset")

                pickMode(before.first)
                // Going back to "follow the system" on a device that is in the mode just left changes nothing on
                // screen, and then there is no restart to wait for.
                if (screen.waitUntil(RESTART_WAIT_MILLIS) { screen.restarted() }) {
                    screen = AppDriver(app.scenario)
                }
            } finally {
                // Whatever happened above, the profile keeps the appearance it started with.
                storage.updateSettings {
                    it.themeMode = before.first
                    it.themeSeedSource = before.second
                    it.accentColorOverride = before.third
                }
                ThemeCache.write(ApplicationProvider.getApplicationContext(), storage.settings.value)
            }
        }

    private fun labelFor(mode: ThemeMode): Int =
        when (mode) {
            ThemeMode.SYSTEM -> R.string.appearance_mode_system
            ThemeMode.LIGHT -> R.string.appearance_mode_light
            ThemeMode.DARK -> R.string.appearance_mode_dark
            ThemeMode.AMOLED -> R.string.appearance_mode_amoled
        }

    private companion object {
        const val ACCENT = "#D81B60"
        const val RESTART_WAIT_MILLIS = 4_000L
    }
}
