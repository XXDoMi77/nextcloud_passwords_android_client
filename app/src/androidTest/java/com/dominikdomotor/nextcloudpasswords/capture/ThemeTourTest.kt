package com.dominikdomotor.nextcloudpasswords.capture

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.EnterServerURLActivity
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.data.AccentColor
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.ui.theme.PaletteGenerator
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeApplier
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeCache
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Walks the app through every seed and mode and saves a picture of each screen, for looking at rather than asserting.
 *
 * Not a test of anything: a camera. `PaletteGeneratorTest` checks the numbers and `ThemeApplierTest` checks they
 * arrive, but whether a palette *looks* right is a judgement, and the judgement needs the screens side by side. This
 * produces them under the app's files directory as `theme-tour/<seed>/<mode>/<nn>-<screen>.png`, which
 * `tools/Capture-ThemeTour.ps1` pulls into a folder on the host.
 *
 * Needs an account on the device: the tour is of the real lists and sheets. Without one it photographs the sign-in
 * screen in each mode and then stops, and says so.
 *
 * Optional runner arguments narrow the run: `seeds` as comma-separated hex colours, `modes` as comma-separated
 * [ThemeMode] names. The script passes both through.
 */
@RunWith(AndroidJUnit4::class)
class ThemeTourTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val output = File(app.filesDir, OUTPUT_DIR)
    private val cache = File(app.filesDir, "theme.cache")

    private var savedCache: ByteArray? = null
    private var savedSettings: Settings? = null
    private var storage: StorageManager? = null

    @Before
    fun remember() {
        savedCache = cache.takeIf { it.exists() }?.readBytes()
        output.deleteRecursively()
    }

    /** Puts the account's own appearance back, so the tour leaves no trace but its pictures. */
    @After
    fun restore() {
        val original = savedSettings
        if (original != null) {
            storage?.updateSettings {
                it.themeMode = original.themeMode
                it.themeSeedSource = original.themeSeedSource
                it.accentColorOverride = original.accentColorOverride
                it.tintedText = original.tintedText
            }
        }
        savedCache?.let(cache::writeBytes) ?: cache.delete()
        AppDriver.onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(ThemeCache.read(app).mode)) }
    }

    @Test
    fun photographEveryScreenInEveryTheme() {
        val seeds = argument("seeds")?.split(",")?.map { AccentColor.parse(it) ?: error("not a colour: $it") } ?: SEEDS
        val modes = argument("modes")?.split(",")?.map(ThemeMode::valueOf) ?: MODES

        val signedIn = findAccount()
        seeds.forEach { seed ->
            modes.forEach { mode ->
                val dir = File(output, "${AccentColor.format(seed).removePrefix("#")}/${mode.name.lowercase()}")
                if (signedIn) tour(seed, mode, dir) else photographSignIn(seed, mode, dir)
            }
        }
        assertTrue("No account on this device, so only the sign-in screen was photographed. Log in and rerun.", signedIn)
    }

    /**
     * Whether there is an account to tour, learnt from the first launch.
     *
     * The storage manager is taken from the activity rather than from Hilt directly, because the activity already
     * has it injected and the test then needs no component of its own.
     */
    private fun findAccount(): Boolean {
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            runCatching { scenario.onActivity { storage = it.storageManager } }
            val rows = AppDriver(scenario).waitForRows()
            if (rows) savedSettings = storage?.settings?.value?.copy()
            return rows && storage != null
        }
    }

    /**
     * Sets the appearance the way the settings screen would, then walks the screens.
     *
     * Through the settings and not only the cache: every activity mirrors the settings back into the cache as soon
     * as they load, so a cache written on its own would be undone by the very activity being photographed.
     */
    private fun tour(seed: Int, mode: ThemeMode, dir: File) {
        val storage = checkNotNull(storage)
        storage.updateSettings {
            it.themeMode = mode
            it.themeSeedSource = ThemeSeedSource.CUSTOM
            it.accentColorOverride = AccentColor.format(seed)
        }
        ThemeCache.write(app, storage.settings.value)
        AppDriver.onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }

        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            val app = AppDriver(scenario)
            val camera = ScreenCamera(dir, app)
            require(app.waitForRows()) { "The password list never appeared for ${AccentColor.format(seed)} / $mode" }
            camera.shoot("01-passwords")

            app.clickFirstRow(R.id.recyclerview_passwords)
            app.waitForDialog()
            camera.shoot("02-password-details", withDialog = true)
            app.closeDialog()

            app.switchTab(R.id.navigation_folders, R.id.folders_list)
            camera.shoot("03-folders")

            // The button animates in after the tab appears, and until it is laid out a click has nowhere to land.
            app.waitForView(R.id.add_folder)
            app.click(R.id.add_folder)
            app.waitForDialog()
            camera.shoot("04-new-folder", withDialog = true)
            app.closeDialog()

            app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
            camera.shoot("05-settings-top")

            app.scrollIntoView(R.id.appearanceSetting)
            camera.shoot("06-settings-appearance")

            app.click(R.id.appearanceSetting)
            app.waitForDialog()
            camera.shoot("07-theme-dialog", withDialog = true)
            app.closeDialog()

            app.scrollIntoView(R.id.accentColourSetting)
            app.click(R.id.accentColourSetting)
            app.waitForDialog()
            camera.shoot("08-accent-dialog", withDialog = true)
            app.closeDialog()

            app.scrollIntoView(R.id.logoutSetting)
            camera.shoot("09-settings-bottom")

            app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
            app.pressBack()
            app.waitForDialog()
            camera.shoot("10-exit-dialog", withDialog = true)
            app.closeDialog()

            // What came after the first ten, in the order the app grew them.
            app.waitForView(R.id.add_password_floatingactionbutton)
            app.click(R.id.add_password_floatingactionbutton)
            app.waitForDialog()
            camera.shoot("11-create-password", withDialog = true)
            app.closeDialog()

            app.click(R.id.search_password_floatingactionbutton)
            app.waitForView(R.id.password_search_input)
            camera.shoot("12-search")
            // Twice if a keyboard came up: the first press may only put that away.
            repeat(2) {
                if (app.shown(R.id.password_search_input)) {
                    app.pressBack()
                    app.waitUntil(SHORT_WAIT_MILLIS) { !app.shown(R.id.password_search_input) }
                }
            }

            app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
            app.scrollIntoView(R.id.passwordViewsSetting)
            app.click(R.id.passwordViewsSetting)
            app.waitForDialog()
            camera.shoot("13-views-dialog", withDialog = true)
            app.closeDialog()

            app.scrollIntoView(R.id.appLockBiometricsSetting)
            camera.shoot("14-settings-security")

            app.click(R.id.appLockSetting)
            app.waitForDialog()
            camera.shoot("15-app-lock-dialog", withDialog = true)
            app.closeDialog()

            app.scrollIntoView(R.id.settingsSearchButton)
            app.click(R.id.settingsSearchButton)
            require(app.waitUntil { app.shown(R.id.settingsSearchLayout) }) { "the settings search did not open" }
            camera.shoot("16-settings-search")
            repeat(2) {
                if (app.shown(R.id.settingsSearchLayout)) {
                    app.pressBack()
                    app.waitUntil(SHORT_WAIT_MILLIS) { !app.shown(R.id.settingsSearchLayout) }
                }
            }
        }
    }

    /** The one screen there is without an account, painted from the cache alone. */
    private fun photographSignIn(seed: Int, mode: ThemeMode, dir: File) {
        ThemeCache.write(
            app,
            Settings(
                accentColorOverride = AccentColor.format(seed),
                themeSeedSource = ThemeSeedSource.CUSTOM,
                themeMode = mode,
            ),
        )
        AppDriver.onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }
        ActivityScenario.launch(EnterServerURLActivity::class.java).use { scenario ->
            ScreenCamera(dir, AppDriver(scenario)).shoot("01-sign-in")
        }
    }

    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    private companion object {
        const val OUTPUT_DIR = "theme-tour"
        const val SHORT_WAIT_MILLIS = 2_000L

        /**
         * The app's own blue, the three pure primaries that stress the generator hardest, two hues between them that
         * a real admin might actually pick, and Nextcloud's default server grey, which is what an un-themed server
         * reports. Forty-eight pictures per seed, so this is the whole list; a `seeds` argument narrows it to one.
         */
        val SEEDS =
            listOf(
                PaletteGenerator.NEXTCLOUD_BLUE,
                0xFFFF0000.toInt(), // red
                0xFF00FF00.toInt(), // green
                0xFF0000FF.toInt(), // blue
                0xFFFF8000.toInt(), // orange
                0xFF8000FF.toInt(), // purple
                0xFF232629.toInt(), // Nextcloud's default theming colour
            )

        /** Every mode, though. SYSTEM is left out only because it is always one of these three on a given device. */
        val MODES = listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AMOLED)
    }
}
