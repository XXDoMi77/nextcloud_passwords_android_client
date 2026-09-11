package com.dominikdomotor.nextcloudpasswords.ui.theme

import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the generated palette, across every seed a user can actually produce.
 *
 * This is the test that replaced a static check of `colors.xml`. It has to be: the colours are no longer written down
 * anywhere, so "is the text readable" is now a question about a function rather than about a file, and a seed nobody
 * anticipated is exactly where it would break. The seeds below are the awkward ones - a fully saturated primary, a
 * near-black, a near-white, and a mid-grey with no hue at all, which is the input that breaks naive generators.
 *
 * Android Studio only flags contrast as an IDE inspection, so nothing caught it in a build or in CI; the app's shaded
 * text sat at 2.6:1 for a long time before anyone noticed by eye.
 */
class PaletteGeneratorTest {
    private val seeds =
        mapOf(
            "nextcloud blue" to PaletteGenerator.NEXTCLOUD_BLUE,
            "pure red" to 0xFFFF0000.toInt(),
            "pure green" to 0xFF00FF00.toInt(),
            "pure yellow" to 0xFFFFFF00.toInt(),
            "near black" to 0xFF050505.toInt(),
            "near white" to 0xFFFAFAFA.toInt(),
            "mid grey" to 0xFF808080.toInt(),
            // Nextcloud's own default theming colour, which a server that has never been re-themed reports.
            "server grey" to 0xFF232629.toInt(),
        )

    private val modes = listOf(Triple("light", false, false), Triple("dark", true, false), Triple("amoled", true, true))

    /** Both text treatments, because the readable one is the default and the tinted one is still a supported look. */
    private val textTreatments = listOf("neutral text" to false, "tinted text" to true)

    @Test
    fun `text is readable on every surface it is shown on`() {
        // Only the pairs the app actually puts on screen. A role pair Material defines but no screen uses would fail
        // here for no one's benefit.
        val bodyPairs =
            listOf(
                "npac_on_surface" to "npac_surface",
                "npac_on_surface_variant" to "npac_surface",
                "npac_on_surface" to "npac_surface_container",
                "npac_on_surface_variant" to "npac_surface_container",
                "npac_on_surface" to "npac_surface_container_high",
                "npac_on_primary" to "npac_primary",
                "npac_on_primary_container" to "npac_primary_container",
                "npac_on_secondary_container" to "npac_secondary_container",
                "npac_on_error_container" to "npac_error_container",
                "npac_inverse_on_surface" to "npac_inverse_surface",
            )
        forEachPalette { name, palette ->
            bodyPairs.forEach { (fg, bg) -> assertReadable(name, palette, fg, bg, NORMAL_TEXT_MINIMUM) }
            // Outlines and icons are the large-text case: they only have to be findable, not legible.
            assertReadable(name, palette, "npac_outline", "npac_surface", LARGE_TEXT_MINIMUM)
        }
    }

    @Test
    fun `labels on a grouped list row are comfortably readable, not merely compliant`() {
        // The folder picker, the share list and the blocked-apps list all put their labels straight onto
        // secondaryContainer. SchemeContent aims its on-container colours at the 4.5:1 floor and no higher, and at
        // that ratio the rows read as washed out - which is what prompted the generator to re-tone them. 4.5 is
        // therefore too permissive a threshold to catch a regression here: this is the pairing that has to be good,
        // not just legal.
        forEachPalette { name, palette ->
            val ratio =
                contrast(palette.getValue("npac_on_secondary_container"), palette.getValue("npac_secondary_container"))
            assertTrue(
                "a list row label in $name is only ${"%.2f".format(ratio)}:1, below $COMFORTABLE_TEXT_MINIMUM:1",
                ratio >= COMFORTABLE_TEXT_MINIMUM,
            )
        }
    }

    @Test
    fun `surfaces stay distinguishable from the containers stacked on them`() {
        // Cards, dialogs, the bottom sheet and the nav bar are told apart from their background only by tone. This is
        // the assertion that stops AMOLED mode from blacking out the whole ramp and losing every edge.
        forEachPalette { name, palette ->
            listOf("npac_surface_container", "npac_surface_container_high").forEach { container ->
                val ratio = contrast(palette.getValue(container), palette.getValue("npac_surface"))
                assertTrue(
                    "$container is indistinguishable from npac_surface in $name",
                    ratio >= SURFACE_SEPARATION_MINIMUM,
                )
            }
        }
    }

    @Test
    fun `filled containers stand out from the surfaces they sit on`() {
        // A tonal button on a dialog, a folder row in the picker, the floating action button over the list: each is
        // told apart from its background by tone alone once the seed is muted, because a grey seed gives the container
        // and the surface the same hue. The server's own default grey and a saturated red both once put the dialog
        // buttons at 1.05:1 against the dialog - present, but not findable.
        val hosted =
            listOf(
                "npac_secondary_container" to "npac_surface_container_high",
                "npac_error_container" to "npac_surface_container_high",
                "npac_primary_container" to "npac_surface",
            )
        forEachPalette { name, palette ->
            hosted.forEach { (container, host) ->
                val ratio = contrast(palette.getValue(container), palette.getValue(host))
                assertTrue(
                    "$container on $host in $name is only ${"%.2f".format(ratio)}:1, below $CONTAINER_MINIMUM:1",
                    ratio >= CONTAINER_MINIMUM,
                )
            }
        }
    }

    @Test
    fun `the navigation bar is tinted in the light, lifted in the dark, and black in pure black`() {
        // Decided by looking at the tour, one answer per mode. In pure black the bar is the bottom of the screen,
        // not a card on it, so it gets no lift: a lit band there is what the mode exists to switch off.
        seeds.forEach { (seedName, seed) ->
            val light = PaletteGenerator.generate(seed, isDark = false, isAmoled = false)
            val dark = PaletteGenerator.generate(seed, isDark = true, isAmoled = false)
            val amoled = PaletteGenerator.generate(seed, isDark = true, isAmoled = true)
            assertReadable("$seedName / light", light, "npac_navigation_bar", "npac_surface", SURFACE_SEPARATION_MINIMUM)
            assertReadable("$seedName / dark", dark, "npac_navigation_bar", "npac_surface", SURFACE_SEPARATION_MINIMUM)
            assertEquals("the pure black bar is not black for $seedName", BLACK, amoled.getValue("npac_navigation_bar"))
        }
    }

    @Test
    fun `amoled paints the window itself black`() {
        seeds.forEach { (seedName, seed) ->
            val palette = PaletteGenerator.generate(seed, isDark = true, isAmoled = true)
            assertEquals("npac_surface is not black for $seedName", BLACK, palette.getValue("npac_surface"))
            assertEquals("npac_background is not black for $seedName", BLACK, palette.getValue("npac_background"))
        }
    }

    @Test
    fun `every slot is opaque except the ripple`() {
        // A translucent surface would let the window show through; a translucent role handed to a tint would wash out.
        // The ripple is the deliberate exception - it is drawn over what it touches.
        forEachPalette { name, palette ->
            palette
                .filterKeys { it != "npac_ripple" }
                .forEach { (slot, color) ->
                    assertEquals("$slot is not opaque in $name", OPAQUE, color.toLong() and OPAQUE)
                }
            val rippleAlpha = (palette.getValue("npac_ripple").toLong() shr ALPHA_SHIFT) and CHANNEL
            assertTrue("the ripple is opaque in $name", rippleAlpha in 1 until CHANNEL)
        }
    }

    @Test
    fun `body text is a shade of grey unless tinting is asked for`() {
        // Text carrying the seed's hue is legible but distracting - a red seed gave pink paragraphs - so by default
        // only the surfaces are tinted. The pure-red seed is the one that makes a regression here obvious.
        seeds.forEach { (seedName, seed) ->
            modes.forEach { (modeName, dark, amoled) ->
                val palette = PaletteGenerator.generate(seed, dark, amoled, tintedText = false)
                BODY_TEXT_SLOTS.forEach { slot ->
                    val color = palette.getValue(slot)
                    val r = (color shr RED_SHIFT) and 0xFF
                    val g = (color shr GREEN_SHIFT) and 0xFF
                    val b = color and 0xFF
                    assertEquals("$slot is not grey for $seedName / $modeName: %06X".format(color and 0xFFFFFF), r, g)
                    assertEquals("$slot is not grey for $seedName / $modeName: %06X".format(color and 0xFFFFFF), g, b)
                }
            }
        }
    }

    @Test
    fun `neutralising the text does not cost contrast`() {
        // Holding the tone and dropping only the chroma is what makes the readable default safe: it must not quietly
        // trade legibility for neutrality. A tenth of a ratio point covers the rounding in the sRGB conversion.
        seeds.forEach { (seedName, seed) ->
            modes.forEach { (modeName, dark, amoled) ->
                val tinted = PaletteGenerator.generate(seed, dark, amoled, tintedText = true)
                val neutral = PaletteGenerator.generate(seed, dark, amoled, tintedText = false)
                val before = contrast(tinted.getValue("npac_on_surface"), tinted.getValue("npac_surface"))
                val after = contrast(neutral.getValue("npac_on_surface"), neutral.getValue("npac_surface"))
                assertTrue(
                    "greying the text cost contrast for $seedName / $modeName: $before:1 -> $after:1",
                    after >= before - CONTRAST_TOLERANCE,
                )
            }
        }
    }

    @Test
    fun `generation is deterministic`() {
        // The palette is regenerated on every activity start. If it were not stable, a rotation would re-tint the app.
        seeds.values.forEach { seed ->
            assertEquals(
                PaletteGenerator.generate(seed, isDark = false, isAmoled = false),
                PaletteGenerator.generate(seed, isDark = false, isAmoled = false),
            )
        }
    }

    @Test
    fun `the generator's slots are exactly the ones the XML declares`() {
        // The two halves are wired by name, and a name that exists on only one side fails silently: the generator's
        // value goes nowhere, or the theme keeps painting a static default. This is the check that catches it.
        val declared = COLOR_ENTRY.findAll(File(STATIC_PALETTE).readText()).map { it.groupValues[1] }.toSet()
        val expected = PaletteGenerator.SLOTS + PaletteGenerator.SLOTS.map(::nightTwin)
        assertEquals("$STATIC_PALETTE does not match PaletteGenerator's slots", expected, declared)
    }

    @Test
    fun `the static defaults are what the generator produces`() {
        // They are the Android 10 palette, so a hand-edit here would show up as that version painting a colour the
        // generator never produces.
        val declared =
            COLOR_ENTRY.findAll(File(STATIC_PALETTE).readText()).associate {
                it.groupValues[1] to it.groupValues[2].toLong(HEX_RADIX).toInt()
            }
        val light = PaletteGenerator.generate(PaletteGenerator.NEXTCLOUD_BLUE, isDark = false, isAmoled = false)
        val dark = PaletteGenerator.generate(PaletteGenerator.NEXTCLOUD_BLUE, isDark = true, isAmoled = false)
        val expected = light + dark.mapKeys { (slot, _) -> nightTwin(slot) }
        assertEquals("$STATIC_PALETTE is stale - regenerate it from PaletteGenerator", expected, declared)
    }

    @Test
    fun `the static palette has no night-qualified twin`() {
        // A resource loader writes only the default configuration, and a night-qualified entry in the APK is the
        // better match whenever the phone is dark - so a values-night copy of these slots would silently beat the
        // generated palette in dark mode on every version that has a loader. The dark defaults are the npac_night_*
        // slots and an overlay instead.
        assertTrue(
            "values-night/theme_colors.xml would override the generated palette in dark mode",
            !File("src/main/res/values-night/theme_colors.xml").exists(),
        )
    }

    @Test
    fun `the night overlay re-points every attribute the theme maps`() {
        // The overlay is what Android 10 paints dark mode with. An attribute the theme maps that the overlay forgets
        // stays on its light default, which reads as one light widget on a dark screen rather than as a mistake.
        val themes = File("src/main/res/values/themes.xml").readText()
        val theme = STYLE_BLOCK("Theme.NextcloudPasswords").find(themes)?.groupValues?.get(1)
        val overlay = STYLE_BLOCK("ThemeOverlay.NextcloudPasswords.NightDefaults").find(themes)?.groupValues?.get(1)
        val mapped = PALETTE_ITEM.findAll(theme.orEmpty()).associate { it.groupValues[1] to it.groupValues[2] }
        val overlaid = PALETTE_ITEM.findAll(overlay.orEmpty()).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(
            "ThemeOverlay.NextcloudPasswords.NightDefaults does not mirror Theme.NextcloudPasswords",
            mapped.mapValues { (_, slot) -> nightTwin(slot) },
            overlaid,
        )
    }

    private fun nightTwin(slot: String): String = slot.replaceFirst("npac_", "npac_${PaletteGenerator.NIGHT_PREFIX}")

    private fun forEachPalette(check: (String, Map<String, Int>) -> Unit) {
        seeds.forEach { (seedName, seed) ->
            modes.forEach { (modeName, dark, amoled) ->
                textTreatments.forEach { (textName, tinted) ->
                    check("$seedName / $modeName / $textName", PaletteGenerator.generate(seed, dark, amoled, tinted))
                }
            }
        }
    }

    private fun assertReadable(
        name: String,
        palette: Map<String, Int>,
        foreground: String,
        background: String,
        minimum: Double,
    ) {
        val ratio = contrast(palette.getValue(foreground), palette.getValue(background))
        assertTrue(
            "$foreground on $background in $name is ${"%.2f".format(ratio)}:1, below $minimum:1",
            ratio >= minimum,
        )
    }

    /** WCAG contrast between two colours. Every slot but the ripple is opaque, so there is no alpha to flatten. */
    private fun contrast(foreground: Int, background: Int): Double {
        val lighter = max(luminance(foreground), luminance(background))
        val darker = min(luminance(foreground), luminance(background))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val v = ((color.toLong() shr shift) and CHANNEL) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(RED_SHIFT) + 0.7152 * channel(GREEN_SHIFT) + 0.0722 * channel(0)
    }

    private companion object {
        const val STATIC_PALETTE = "src/main/res/values/theme_colors.xml"
        val COLOR_ENTRY = Regex("""<color name="([^"]+)">#([0-9A-Fa-f]{6,8})</color>""")

        /** An attribute mapped at a palette slot: `<item name="colorSurface">@color/npac_surface</item>`. */
        val PALETTE_ITEM = Regex("""<item name="([^"]+)">@color/(npac_[a-z_]+)</item>""")

        /** The body of one named style. */
        val STYLE_BLOCK = { name: String ->
            Regex("""<style name="${Regex.escape(name)}"[^>]*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL)
        }

        /** WCAG AA for body text. */
        const val NORMAL_TEXT_MINIMUM = 4.5

        /** WCAG AA for large or bold text, and for icons. */
        const val LARGE_TEXT_MINIMUM = 3.0

        /** WCAG AAA. What the app's most-used text-on-container pairing is held to. */
        const val COMFORTABLE_TEXT_MINIMUM = 7.0

        /** Enough for an edge to be visible without the container reading as a different colour. */
        const val SURFACE_SEPARATION_MINIMUM = 1.05

        /** A filled control has to be findable by tone alone, since a muted seed gives it the surface's own hue. */
        const val CONTAINER_MINIMUM = 1.3

        const val BLACK = 0xFF000000.toInt()
        const val OPAQUE = 0xFF000000L
        const val CHANNEL = 0xFFL
        const val ALPHA_SHIFT = 24
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
        const val HEX_RADIX = 16

        /** Enough to absorb the rounding in the HCT-to-sRGB conversion, not enough to hide a real regression. */
        const val CONTRAST_TOLERANCE = 0.1

        /** The roles that carry body copy, and therefore the ones the tinting toggle applies to. */
        val BODY_TEXT_SLOTS =
            listOf("npac_on_surface", "npac_on_surface_variant", "npac_on_background", "npac_inverse_on_surface")
    }
}
