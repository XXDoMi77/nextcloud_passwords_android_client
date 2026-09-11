package com.dominikdomotor.nextcloudpasswords.ui.theme

import java.io.File
import org.junit.Ignore
import org.junit.Test

/**
 * Regenerates the static default palettes in `values/theme_colors.xml`.
 *
 * Not a test - a tool, which is why it is `@Ignore`d and never runs in the suite. That XML file is the palette the app
 * paints on Android 10, and it has to be byte-for-byte what [PaletteGenerator] produces; `PaletteGeneratorTest`
 * asserts exactly that and will fail if it drifts. This is how to make them agree again after a change to the
 * generator or the default seed:
 * ```
 * ./gradlew :app:testDebugUnitTest --tests '*PaletteXmlDumpTest*' -Dtest.single.ignored=true
 * ```
 *
 * or simply remove the `@Ignore` for one run. It writes relative to the module directory, which is the working
 * directory a unit test gets.
 */
@Ignore("A generator, not a test. Remove this annotation for one run to regenerate theme_colors.xml.")
class PaletteXmlDumpTest {
    @Test
    fun regenerateStaticDefaults() {
        val light = entries(dark = false, prefix = "")
        val dark = entries(dark = true, prefix = PaletteGenerator.NIGHT_PREFIX)
        File("src/main/res/values/theme_colors.xml")
            .writeText(HEADER + "<resources>\n" + light + "\n\n" + NIGHT_HEADER + dark + "\n</resources>\n")
    }

    private fun entries(dark: Boolean, prefix: String): String =
        PaletteGenerator.generate(PaletteGenerator.NEXTCLOUD_BLUE, dark, isAmoled = false).entries.joinToString("\n") {
            (name, value) ->
            "    <color name=\"${name.replaceFirst("npac_", "npac_$prefix")}\">#%08X</color>".format(value)
        }

    private companion object {
        val HEADER =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <!--
                The palette slots, and their static defaults.

                Every value here is generated from the app's own #0082C9 by PaletteGenerator, and replaced at
                runtime by ThemeApplier once a seed is known. They are what the app paints with on Android 10,
                where there is no ResourcesLoader.

                Deliberately no values-night twin. A resource loader only writes the default configuration, and a
                night-qualified entry in the APK is a better match than a loader's entry in the dark - so a
                values-night file would beat the generated palette every time the phone was in dark mode. The
                dark defaults are a second set of slots instead, and ThemeApplier applies them through
                ThemeOverlay.NextcloudPasswords.NightDefaults where there is no loader.

                Do not hand-edit: regenerate with PaletteXmlDumpTest.
            -->

            """
                .trimIndent()
                .trimStart() + "\n"

        const val NIGHT_HEADER = "    <!-- The same seed in dark mode, for the overlay. -->\n"
    }
}
