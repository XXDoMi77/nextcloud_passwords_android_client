package com.dominikdomotor.nextcloudpasswords.ui.theme

import android.app.Activity
import android.content.Context
import androidx.annotation.AttrRes
import androidx.appcompat.R as AppCompatR
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.EnterServerURLActivity
import com.dominikdomotor.nextcloudpasswords.data.AccentColor
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.R as MaterialR
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that a real activity is painted with exactly the palette the generator produced for its theme.
 *
 * `PaletteGeneratorTest` proves the palette is right; this proves it arrives. Everything between the two only exists
 * on a device - the `ResourcesLoader`, Material's personalized-colours overlay, AppCompat's night-mode resolution,
 * the dialog and bottom-sheet theme wrappers - and every one of them has silently swapped a colour at some point:
 * the overlay once pointed every dialog at baseline purple, and later replaced the hint colour with a 38% one. So
 * each Material role is resolved through the activity's theme, the way a widget would resolve it at inflation, and
 * compared with the generator's value for that seed and mode.
 *
 * Runs against `EnterServerURLActivity`: it needs no account and shows no splash, so the theme is the only thing the
 * activity does before it can be inspected.
 */
@RunWith(AndroidJUnit4::class)
class ThemeApplierTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val cache = File(app.filesDir, "theme.cache")
    private var savedCache: ByteArray? = null

    @Before
    fun rememberTheme() {
        savedCache = cache.takeIf { it.exists() }?.readBytes()
    }

    /** The device keeps whatever theme it had, so a test run is not a visible change to the emulator. */
    @After
    fun restoreTheme() {
        savedCache?.let(cache::writeBytes) ?: cache.delete()
        onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(ThemeCache.read(app).mode)) }
    }

    @Test
    fun everyRoleFollowsTheSeedInEveryMode() {
        SEEDS.forEach { seed -> ThemeMode.entries.forEach { mode -> assertPainted(seed, mode, tintedText = false) } }
    }

    @Test
    fun tintedTextReachesTheScreen() {
        assertPainted(SEEDS.first(), ThemeMode.LIGHT, tintedText = true)
        assertPainted(SEEDS.first(), ThemeMode.DARK, tintedText = true)
    }

    private fun assertPainted(seed: Int, mode: ThemeMode, tintedText: Boolean) {
        val label = "${AccentColor.format(seed)} / $mode / tinted=$tintedText"
        ThemeCache.write(
            app,
            Settings(
                accentColorOverride = AccentColor.format(seed),
                themeSeedSource = ThemeSeedSource.CUSTOM,
                themeMode = mode,
                tintedText = tintedText,
            ),
        )
        onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }

        ActivityScenario.launch(EnterServerURLActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val expected = PaletteGenerator.generate(seed, ThemeApplier.isDark(activity), mode.isAmoled, tintedText)

                ROLES.forEach { (slot, attr) -> assertRole(label, slot, expected, activity, attr) }
                // The attributes Material's overlay rewrites to its own selectors. Each has to come back as the opaque
                // slot our theme names, or the runtime palette and the static one would disagree on screen.
                assertRole(label, "npac_on_surface_variant", expected, activity, android.R.attr.textColorHint)
                assertRole(label, "npac_on_surface", expected, activity, android.R.attr.textColorPrimary)
                assertRole(label, "npac_on_surface_variant", expected, activity, android.R.attr.textColorSecondary)
                assertRole(label, "npac_on_surface_variant", expected, activity, AppCompatR.attr.colorControlNormal)
                assertRole(label, "npac_primary", expected, activity, AppCompatR.attr.colorControlActivated)
                assertRole(label, "npac_ripple", expected, activity, AppCompatR.attr.colorControlHighlight)

                // Dialogs and sheets inflate against their own theme wrappers, which inherit from the activity - the
                // place a full dialog theme once reverted every dialog to Material's defaults.
                val dialog = AppDialog(activity).context
                val dialogSurface = MaterialR.attr.colorSurfaceContainerHigh
                assertRole(label, "npac_surface_container_high", expected, dialog, dialogSurface)
                assertRole(label, "npac_secondary_container", expected, dialog, MaterialR.attr.colorSecondaryContainer)
                assertRole(label, "npac_error_container", expected, dialog, MaterialR.attr.colorErrorContainer)
                val sheet = BottomSheetDialog(activity).context
                val sheetSurface = MaterialR.attr.colorSurfaceContainerLow
                assertRole(label, "npac_surface_container_low", expected, sheet, sheetSurface)
                assertRole(label, "npac_on_surface", expected, sheet, MaterialR.attr.colorOnSurface)

                assertSystemBars(label, expected, activity)
            }
        }
    }

    private fun assertRole(
        label: String,
        slot: String,
        expected: Map<String, Int>,
        context: Context,
        @AttrRes attr: Int,
    ) {
        assertEquals("$slot in $label", hex(expected.getValue(slot)), hex(context.themeColor(attr)))
    }

    /** The bar icons are chosen from the surface's luminance, so a light surface in dark mode gets dark icons. */
    private fun assertSystemBars(label: String, expected: Map<String, Int>, activity: Activity) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val lightSurface = AccentColor.contrastingTextOn(expected.getValue("npac_surface")) == AccentColor.BLACK
        assertEquals("status bar icons in $label", lightSurface, controller.isAppearanceLightStatusBars)
        assertEquals("navigation bar icons in $label", lightSurface, controller.isAppearanceLightNavigationBars)
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun hex(color: Int): String = "#%08X".format(color)

    private companion object {
        /**
         * Never the default blue. An activity painted with the default seed treats its theme as provisional and
         * recreates itself once the settings flow reports a different one - which here is the emulator's own theme,
         * not the one under test. Any other seed is applied exactly once.
         */
        val SEEDS =
            listOf(
                0xFFFF0000.toInt(), // pure red: light tones clamp to one pink, the worst case for containers
                0xFF232629.toInt(), // Nextcloud's default theming colour, a near-neutral grey
                0xFF00FF00.toInt(), // pure green: a pale seed, so primaryContainer is lighter than the surface
            )

        /** Every slot the generator produces, and the theme attribute it is mapped to. */
        val ROLES =
            mapOf(
                "npac_primary" to AppCompatR.attr.colorPrimary,
                "npac_on_primary" to MaterialR.attr.colorOnPrimary,
                "npac_primary_container" to MaterialR.attr.colorPrimaryContainer,
                "npac_on_primary_container" to MaterialR.attr.colorOnPrimaryContainer,
                "npac_inverse_primary" to MaterialR.attr.colorPrimaryInverse,
                "npac_secondary" to MaterialR.attr.colorSecondary,
                "npac_on_secondary" to MaterialR.attr.colorOnSecondary,
                "npac_secondary_container" to MaterialR.attr.colorSecondaryContainer,
                "npac_on_secondary_container" to MaterialR.attr.colorOnSecondaryContainer,
                "npac_tertiary" to MaterialR.attr.colorTertiary,
                "npac_on_tertiary" to MaterialR.attr.colorOnTertiary,
                "npac_tertiary_container" to MaterialR.attr.colorTertiaryContainer,
                "npac_on_tertiary_container" to MaterialR.attr.colorOnTertiaryContainer,
                "npac_background" to android.R.attr.colorBackground,
                "npac_on_background" to MaterialR.attr.colorOnBackground,
                "npac_surface" to MaterialR.attr.colorSurface,
                "npac_on_surface" to MaterialR.attr.colorOnSurface,
                "npac_surface_variant" to MaterialR.attr.colorSurfaceVariant,
                "npac_on_surface_variant" to MaterialR.attr.colorOnSurfaceVariant,
                "npac_surface_dim" to MaterialR.attr.colorSurfaceDim,
                "npac_surface_bright" to MaterialR.attr.colorSurfaceBright,
                "npac_surface_container_lowest" to MaterialR.attr.colorSurfaceContainerLowest,
                "npac_surface_container_low" to MaterialR.attr.colorSurfaceContainerLow,
                "npac_surface_container" to MaterialR.attr.colorSurfaceContainer,
                "npac_surface_container_high" to MaterialR.attr.colorSurfaceContainerHigh,
                "npac_surface_container_highest" to MaterialR.attr.colorSurfaceContainerHighest,
                "npac_inverse_surface" to MaterialR.attr.colorSurfaceInverse,
                "npac_inverse_on_surface" to MaterialR.attr.colorOnSurfaceInverse,
                "npac_outline" to MaterialR.attr.colorOutline,
                "npac_outline_variant" to MaterialR.attr.colorOutlineVariant,
                "npac_error" to AppCompatR.attr.colorError,
                "npac_on_error" to MaterialR.attr.colorOnError,
                "npac_error_container" to MaterialR.attr.colorErrorContainer,
                "npac_on_error_container" to MaterialR.attr.colorOnErrorContainer,
                "npac_ripple" to AppCompatR.attr.colorControlHighlight,
                "npac_navigation_bar" to R.attr.colorNavigationBar,
            )
    }
}
