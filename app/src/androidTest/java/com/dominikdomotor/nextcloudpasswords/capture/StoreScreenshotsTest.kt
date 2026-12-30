package com.dominikdomotor.nextcloudpasswords.capture

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.data.AccentColor
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.fragments.folders.FolderListItem
import com.dominikdomotor.nextcloudpasswords.fragments.folders.FoldersRecyclerViewAdapter
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.ui.PasswordListAdapter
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
 * Photographs the store and README set: the same screens, framed the same way, every release.
 *
 * Driven like `ThemeTourTest` - in the app, on the main thread, nothing waiting on a sleep - but photographed by the
 * host. A drawing made in-process has no status bar, no gesture pill and no keyboard in it, and the store pictures
 * want all three, so for each shot this test raises the screen, drops a marker in its files directory and waits for
 * the release folder's capture script to take the picture through the emulator console and acknowledge it. That
 * capture is host-side, so the app's secure windows do not blank it.
 *
 * The set is a fixed sequence rather than a list, because each shot sets up the next: the search filters the list
 * the detail sheet is opened from, and the detail sheet is closed before the folders are opened.
 *
 * Runner arguments: `accent` (six hex digits, Nextcloud blue by default), `folder` (the folder to open for the
 * breadcrumb shot), `detail` (the label of the entry to open) and `query` (what to search for, which must find
 * that entry).
 */
@RunWith(AndroidJUnit4::class)
class StoreScreenshotsTest {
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

    /** Puts the account's own appearance and sheet preference back. */
    @After
    fun restore() {
        val original = savedSettings
        if (original != null) {
            storage?.updateSettings {
                it.themeMode = original.themeMode
                it.themeSeedSource = original.themeSeedSource
                it.accentColorOverride = original.accentColorOverride
                it.tintedText = original.tintedText
                it.expandBottomSheet = original.expandBottomSheet
            }
        }
        savedCache?.let(cache::writeBytes) ?: cache.delete()
        AppDriver.onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(ThemeCache.read(app).mode)) }
    }

    @Test
    fun photographTheStoreSet() {
        val seed = argument("accent")?.let { AccentColor.parse(it) ?: error("not a colour: $it") } ?: DEFAULT_SEED
        // Decoded: a label with a space in it cannot cross the device's command line whole, so the script escapes it.
        val folder = argument("folder")?.let(Uri::decode) ?: DEFAULT_FOLDER
        val detail = argument("detail")?.let(Uri::decode) ?: DEFAULT_DETAIL
        val query = argument("query")?.let(Uri::decode) ?: DEFAULT_QUERY

        val signedIn = findAccount()
        assertTrue("No account on this device. Log in and rerun.", signedIn)

        appear(seed, ThemeMode.LIGHT)
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            val app = AppDriver(scenario)
            val camera = HostCamera(output)
            require(app.waitForRows()) { "The password list never appeared" }
            // Whatever was copied last, on the device or on the host it shares a clipboard with, shows up as a chip
            // above the keyboard in the search and create shots. Cleared while the app is in front, which is the
            // only time an app may touch the clipboard.
            AppDriver.onMain { this.app.getSystemService(ClipboardManager::class.java).clearPrimaryClip() }
            camera.shoot("01-overview")

            // Framed by measurement: the heading is scrolled to the first line, whatever sits above it this release.
            app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
            app.scrollTextToTop(app.string(R.string.password_generation))
            camera.shoot("05-password-generation")

            app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
            app.click(R.id.search_password_floatingactionbutton)
            app.waitForView(R.id.password_search_input)
            app.type(app.fieldOf(R.id.password_search_input), query)
            require(app.waitUntil { app.rowCount(R.id.recyclerview_passwords) > 0 }) { "searching for '$query' found nothing" }
            // The point of this shot is the keyboard.
            app.showKeyboard(app.fieldOf(R.id.password_search_input))
            camera.shoot("03-search")

            // As after a touch: driven by calls and not by taps, the card would open with a focus ring on its first
            // button, which nobody who tapped the row would see.
            InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
            openEntry(app, detail)
            app.waitForDialog()
            // The card opens with the password masked; the picture is of an entry being read.
            if (checkNotNull(storage).settings.value.hidePasswords) app.revealPassword(app.string(R.string.password))
            camera.shoot("06-password-detail")
            app.closeDialog()
            // Back closes the search, which the list behind the next sheet should not be filtered by - twice if the
            // keyboard is still up, since the first press only puts that away.
            repeat(2) {
                if (app.shown(R.id.password_search_input)) {
                    app.pressBack()
                    app.waitUntil(SHORT_WAIT_MILLIS) { !app.shown(R.id.password_search_input) }
                }
            }
            require(!app.shown(R.id.password_search_input)) { "the search did not close" }

            // Stepped into a folder, so the breadcrumb has a trail to show; at the root it is a single crumb.
            app.switchTab(R.id.navigation_folders, R.id.folders_list)
            openFolder(app, folder)
            camera.shoot("07-folders")

            // Only the creation card is expanded; the detail card above wants its natural height over the list.
            checkNotNull(storage).updateSettings { it.expandBottomSheet = true }
            app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
            app.waitForView(R.id.add_password_floatingactionbutton)
            app.click(R.id.add_password_floatingactionbutton)
            app.waitForDialog()
            app.type(app.fieldWithHint(app.string(R.string.label)), SAMPLE_LABEL)
            app.type(app.fieldWithHint(app.string(R.string.username)), SAMPLE_USERNAME)
            app.type(app.fieldWithHint(app.string(R.string.url)), SAMPLE_URL)
            app.clickDescription(app.string(R.string.generate_password))
            app.revealPassword(app.string(R.string.password))
            // The keyboard stays up for this card: the sheet sits higher with it open, and the filled fields are the
            // point of the picture.
            app.showKeyboard(app.fieldWithHint(app.string(R.string.url)))
            camera.shoot("04-create-password")
            // Backing out of a half-filled card asks before discarding it - after a first back press that only puts
            // the keyboard away.
            val yes = app.string(R.string.yes)
            repeat(2) {
                if (!app.shownText(yes)) {
                    app.pressBack()
                    app.waitUntil(SHORT_WAIT_MILLIS) { app.shownText(yes) }
                }
            }
            app.clickText(yes)
            require(app.waitUntil { app.dialogRoot() == null }) { "the create sheet did not close" }
        }

        appear(seed, ThemeMode.DARK)
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            val app = AppDriver(scenario)
            require(app.waitForRows()) { "The password list never appeared in the dark" }
            HostCamera(output).shoot("08-overview-night")
        }
    }

    /**
     * Opens the entry labelled [label] from wherever it is in the list.
     *
     * Found in the adapter rather than on screen, because a search can leave the wanted row below the fold, and the
     * error names what is there so a run on another account can be pointed at one of its own entries.
     */
    private fun openEntry(app: AppDriver, label: String) {
        var index = -1
        var labels = emptyList<String>()
        app.act(R.id.recyclerview_passwords) { list ->
            val entries = (list as RecyclerView).adapter as PasswordListAdapter
            labels = entries.currentList.map { it.label }
            index = labels.indexOf(label)
            if (index >= 0) list.scrollToPosition(index)
        }
        require(index >= 0) { "no entry is labelled '$label'; the list holds ${labels.take(8)}" }
        require(app.waitUntil { app.shownTextIn(R.id.recyclerview_passwords, label) }) { "'$label' never scrolled into view" }
        app.clickText(label)
    }

    /**
     * Asks the host for the picture and waits until it has been taken.
     *
     * A request file names the shot; the script watching the directory captures the emulator's screen and answers
     * with an acknowledgement file. Both are removed afterwards, so a stale one cannot answer the next request.
     */
    private class HostCamera(private val dir: File) {
        fun shoot(name: String) {
            // A beat for whatever is still settling - a ripple, a keyboard's last frame, a sheet's slide.
            Thread.sleep(SETTLE_MILLIS)
            dir.mkdirs()
            val request = File(dir, "request-$name")
            val ack = File(dir, "ack-$name")
            request.writeText(name)
            val deadline = System.currentTimeMillis() + HOST_TIMEOUT_MILLIS
            while (!ack.exists()) {
                check(System.currentTimeMillis() < deadline) { "the host did not photograph $name" }
                Thread.sleep(HOST_POLL_MILLIS)
            }
            ack.delete()
            request.delete()
        }
    }

    /**
     * Steps into the folder labelled [label], if the account has one, so the breadcrumb has a trail to show.
     *
     * The row is found in the adapter and opened through the row's own listener, and the wait is on the breadcrumb
     * rather than on the list: a password inside the folder may well carry the folder's name too.
     */
    private fun openFolder(app: AppDriver, label: String) {
        var index = -1
        app.act(R.id.folders_list) { list ->
            val rows = (list as RecyclerView).adapter as FoldersRecyclerViewAdapter
            index = rows.currentList.indexOfFirst { it is FolderListItem.FolderRow && it.folder.label == label }
            if (index >= 0) list.scrollToPosition(index)
        }
        if (index < 0) {
            Log.w(TAG, "no '$label' folder on this account; the breadcrumb will show only Home")
            return
        }
        app.act(R.id.folders_list) { list ->
            checkNotNull((list as RecyclerView).findViewHolderForAdapterPosition(index)) { "the $label row is not laid out" }
                .itemView
                .performClick()
        }
        require(app.waitUntil { app.shownTextIn(R.id.breadcrumb_container, label) }) { "the $label folder did not open" }
    }

    private fun findAccount(): Boolean {
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            runCatching { scenario.onActivity { storage = it.storageManager } }
            val rows = AppDriver(scenario).waitForRows()
            if (rows) savedSettings = storage?.settings?.value?.copy()
            return rows && storage != null
        }
    }

    /** Sets the appearance the way the settings screen would, so the next launch paints with it. */
    private fun appear(seed: Int, mode: ThemeMode) {
        val storage = checkNotNull(storage)
        storage.updateSettings {
            it.themeMode = mode
            it.themeSeedSource = ThemeSeedSource.CUSTOM
            it.accentColorOverride = AccentColor.format(seed)
        }
        ThemeCache.write(app, storage.settings.value)
        AppDriver.onMain { AppCompatDelegate.setDefaultNightMode(ThemeApplier.nightModeFor(mode)) }
    }

    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    private companion object {
        const val TAG = "StoreShots"
        const val OUTPUT_DIR = "store-shots"
        const val SETTLE_MILLIS = 400L
        const val SHORT_WAIT_MILLIS = 2_000L
        const val HOST_POLL_MILLIS = 100L
        const val HOST_TIMEOUT_MILLIS = 30_000L
        val DEFAULT_SEED = PaletteGenerator.NEXTCLOUD_BLUE
        const val DEFAULT_FOLDER = "Private"
        const val DEFAULT_DETAIL = "Epic Games Store"
        const val DEFAULT_QUERY = "ep"

        /** Filled in like a real entry rather than left blank. */
        const val SAMPLE_LABEL = "Spotify"
        const val SAMPLE_USERNAME = "john.doe@example.com"
        const val SAMPLE_URL = "https://spotify.com"
    }
}
