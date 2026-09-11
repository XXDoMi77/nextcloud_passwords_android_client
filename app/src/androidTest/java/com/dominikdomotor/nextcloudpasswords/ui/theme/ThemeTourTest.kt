package com.dominikdomotor.nextcloudpasswords.ui.theme

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inspector.WindowInspector
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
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
 * Every picture is drawn from inside the app: the window's decor view, and the dialog's if one is up, rendered into a
 * bitmap and composited. That is what makes it immune to `FLAG_SECURE`. A screenshot taken by the system comes out
 * black while the app's own windows are marked secure, and this app marks them secure by default - a capture that
 * needs "Allow screenshots" switched on first is one that quietly stops working the day the setting is off.
 *
 * No Espresso. Its actions inject touches through a hidden `InputManager` method that Android 17 removed, and its
 * window lookup stopped finding dialogs there too. Everything here is done on the main thread against the views
 * themselves - click listeners, scroll requests, the platform's own list of window roots - which works on every
 * version and has the side benefit of never racing a departing sheet for a touch.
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
        onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(ThemeCache.read(app).mode)) }
    }

    @Test
    fun photographEveryScreenInEveryTheme() {
        val seeds = argument("seeds")?.split(",")?.map { AccentColor.parse(it) ?: error("not a colour: $it") } ?: SEEDS
        val modes = argument("modes")?.split(",")?.map(ThemeMode::valueOf) ?: MODES

        val signedIn = findAccount()
        seeds.forEach { seed ->
            modes.forEach { mode ->
                val dir = File(output, "${AccentColor.format(seed).removePrefix("#")}/${mode.name.lowercase()}")
                dir.mkdirs()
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
            val rows = waitForRows(scenario)
            if (rows) savedSettings = storage?.settings?.value?.copy()
            return rows && storage != null
        }
    }

    /**
     * Waits until the password list is on screen with rows in it, or the app has gone to the sign-in screen.
     *
     * Rows on screen, not items in the adapter: during a first sync the list is hidden behind a progress bar while
     * the adapter already holds what has arrived. The wait is generous for the same reason - a first sync fetches
     * everything - and a signed-out app is recognised at once, because it finishes this activity on its way out.
     */
    private fun waitForRows(scenario: ActivityScenario<out Activity>): Boolean {
        val deadline = System.currentTimeMillis() + FIRST_SYNC_MILLIS
        while (System.currentTimeMillis() < deadline) {
            if (scenario.state == Lifecycle.State.DESTROYED) return false
            var shown = false
            runCatching {
                scenario.onActivity {
                    val list = it.findViewById<RecyclerView>(R.id.recyclerview_passwords)
                    shown = list != null && list.isShown && list.childCount > 0
                }
            }
            if (shown) return true
            Thread.sleep(POLL_MILLIS)
        }
        Log.w(TAG, "The password list stayed empty for ${FIRST_SYNC_MILLIS / 1000}s")
        return false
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
        onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }

        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            val decor = decorOf(scenario)
            val camera = Camera(dir, decor)
            require(waitForRows(scenario)) { "The password list never appeared for ${AccentColor.format(seed)} / $mode" }
            camera.shoot("passwords")

            // The row's listener sits on the card inside it, not on the row itself.
            scenario.act(R.id.recyclerview_passwords) {
                val row = checkNotNull((it as RecyclerView).findViewHolderForAdapterPosition(0)) { "no rows" }.itemView
                row.findViewById<View>(R.id.constraint_layout_cardview_password).performClick()
            }
            waitForDialog(decor)
            camera.shoot("password-details", withDialog = true)
            closeDialog(decor)

            switchTab(scenario, R.id.navigation_folders, R.id.folders_list)
            camera.shoot("folders")

            // The button animates in after the tab appears, and until it is laid out a click has nowhere to land.
            waitForView(scenario, R.id.add_folder)
            scenario.act(R.id.add_folder) { it.performClick() }
            waitForDialog(decor)
            camera.shoot("new-folder", withDialog = true)
            closeDialog(decor)

            switchTab(scenario, R.id.navigation_settings, R.id.openAutofillOptionsSetting)
            camera.shoot("settings-top")

            scenario.act(R.id.appearanceSetting) { it.scrollIntoView() }
            camera.shoot("settings-appearance")

            scenario.act(R.id.appearanceSetting) { it.performClick() }
            waitForDialog(decor)
            camera.shoot("theme-dialog", withDialog = true)
            closeDialog(decor)

            scenario.act(R.id.accentColourSetting) {
                it.scrollIntoView()
                it.performClick()
            }
            waitForDialog(decor)
            camera.shoot("accent-dialog", withDialog = true)
            closeDialog(decor)

            scenario.act(R.id.logoutSetting) { it.scrollIntoView() }
            camera.shoot("settings-bottom")

            switchTab(scenario, R.id.navigation_passwords, R.id.recyclerview_passwords)
            pressBackKey()
            waitForDialog(decor)
            camera.shoot("exit-dialog", withDialog = true)
            closeDialog(decor)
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
        onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }
        ActivityScenario.launch(EnterServerURLActivity::class.java).use { scenario ->
            Camera(dir, decorOf(scenario)).shoot("sign-in")
        }
    }

    /** Draws the screen, and the dialog over it, into numbered files. */
    private inner class Camera(private val dir: File, private val activityDecor: View) {
        private var frame = 0

        fun shoot(name: String, withDialog: Boolean = false) {
            // A beat between the last action and the picture, for whatever is still settling - a ripple fading, a
            // list finishing its layout, a sheet at the end of its slide. The script turns the system animation
            // scales off for the run, so this is a margin rather than a wait.
            Thread.sleep(SETTLE_MILLIS)
            lateinit var picture: Bitmap
            onMain {
                picture = draw(activityDecor)
                if (withDialog) {
                    val dialog = checkNotNull(dialogRoot(activityDecor)) { "no dialog to photograph for $name" }
                    val at = IntArray(2)
                    dialog.getLocationOnScreen(at)
                    Canvas(picture).apply {
                        drawColor(DIM)
                        drawBitmap(draw(dialog), at[0].toFloat(), at[1].toFloat(), null)
                    }
                }
            }
            frame += 1
            File(dir, "%02d-%s.png".format(frame, name)).outputStream().use {
                picture.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it)
            }
        }

        private fun draw(view: View): Bitmap =
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    /**
     * The root view of a dialog or sheet window, if one is up over [activityDecor].
     *
     * The platform's own list of the process's window roots, which is public API and needs no reflection into
     * `WindowManagerGlobal`. Main thread only, like everything else that touches views.
     */
    private fun dialogRoot(activityDecor: View): View? =
        WindowInspector.getGlobalWindowViews().lastOrNull { it !== activityDecor && it.isAttachedToWindow && it.isShown }

    private fun decorOf(scenario: ActivityScenario<out Activity>): View {
        lateinit var decor: View
        scenario.onActivity { decor = it.window.decorView }
        return decor
    }

    /**
     * Runs [action] on one of the activity's views, on the main thread.
     *
     * A click listener opens the same screen a touch would, without the touch: no injector to initialise, and no
     * race with a departing sheet for which window the touch lands in.
     */
    private fun ActivityScenario<out Activity>.act(id: Int, action: (View) -> Unit) = onActivity { activity ->
        action(checkNotNull(activity.findViewById(id)) { "no view ${activity.resources.getResourceEntryName(id)}" })
    }

    /** Brings the view into its scroll parent's viewport, the way a scroll-to action would. */
    private fun View.scrollIntoView() {
        requestRectangleOnScreen(Rect(0, 0, width, height), true)
    }

    /**
     * The back key, sent through the instrumentation.
     *
     * The instrumentation has always been able to send a key to the app it is instrumenting, and this is the only
     * injection the tour needs.
     */
    private fun pressBackKey() = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

    /**
     * Backs out of the dialog or sheet and waits until it is gone and the activity has the window again.
     *
     * The wait is the point. A sheet slides away over a few frames, and a tap sent straight after the back press
     * would land in the departing sheet, not on the tab bar.
     */
    private fun closeDialog(activityDecor: View) {
        pressBackKey()
        require(waitUntil { dialogRoot(activityDecor) == null && activityDecor.hasWindowFocus() }) {
            "the dialog did not close"
        }
    }

    private fun waitForDialog(activityDecor: View) {
        require(waitUntil { dialogRoot(activityDecor) != null }) { "no dialog appeared" }
    }

    /**
     * Taps a tab and waits for the switch to finish, not merely to start.
     *
     * The tabs are kept alive and shown or hidden with an animation, and the incoming tab's views are "shown" from the
     * first frame of it - a picture taken then has both tabs on it, one sliding over the other. The outgoing tab's
     * view only stops being shown when its animation ends, so that is what is waited for: exactly one tab on screen.
     */
    private fun switchTab(scenario: ActivityScenario<out Activity>, navigationId: Int, markerId: Int) {
        scenario.act(navigationId) { it.performClick() }
        require(
            waitUntil {
                var settled = false
                scenario.onActivity { activity ->
                    val tabs = (activity as FragmentActivity).supportFragmentManager.fragments
                    settled = activity.findViewById<View>(markerId)?.isShown == true && tabs.count { it.view?.isShown == true } == 1
                }
                settled
            }
        ) {
            "the ${app.resources.getResourceEntryName(navigationId)} tab never settled"
        }
    }

    private fun waitForView(scenario: ActivityScenario<out Activity>, id: Int) {
        require(waitUntil { scenario.shown(id) }) { "${app.resources.getResourceEntryName(id)} never appeared" }
    }

    /** Main thread only: called from inside [waitUntil]. */
    private fun ActivityScenario<out Activity>.shown(id: Int): Boolean {
        var shown = false
        onActivity { shown = it.findViewById<View>(id)?.isShown == true }
        return shown
    }

    /**
     * Polls a condition evaluated on the main thread.
     *
     * Lists load and dialogs open on their own schedule - off the main thread, or a frame later - and there is no
     * one signal to wait on, so the tour asks again every few frames until the screen agrees or time runs out.
     */
    private fun waitUntil(timeoutMillis: Long = WAIT_MILLIS, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            var met = false
            runCatching { onMain { met = condition() } }
            if (met) return true
            Thread.sleep(POLL_MILLIS)
        }
        return false
    }

    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private companion object {
        const val TAG = "ThemeTour"
        const val OUTPUT_DIR = "theme-tour"
        const val WAIT_MILLIS = 15_000L

        /** Long enough for a first sync after signing in, which fetches every password and folder. */
        const val FIRST_SYNC_MILLIS = 90_000L
        const val POLL_MILLIS = 200L

        /** The pause before each picture, once the screen says it is ready. */
        const val SETTLE_MILLIS = 250L
        const val PNG_QUALITY = 100

        /** Roughly the scrim a Material dialog draws over the activity. */
        val DIM = Color.argb(0x60, 0, 0, 0)

        /**
         * The app's own blue, the three pure primaries that stress the generator hardest, two hues between them that
         * a real admin might actually pick, and Nextcloud's default server grey, which is what an un-themed server
         * reports. Thirty pictures per seed, so this is the whole list; a `seeds` argument narrows it to one.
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
