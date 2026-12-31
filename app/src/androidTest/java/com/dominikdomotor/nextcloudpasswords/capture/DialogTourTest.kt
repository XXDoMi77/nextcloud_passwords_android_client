package com.dominikdomotor.nextcloudpasswords.capture

import kotlinx.coroutines.MainScope
import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import com.dominikdomotor.nextcloudpasswords.ui.EntryChooser
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.TagPicker
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AccentColorDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AppLockDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AppearanceDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AutofillBlockedAppsDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AutofillHintWordsDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AutofillRememberedDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.ChromeAutofillDialog
import com.dominikdomotor.nextcloudpasswords.fragments.settings.PasswordViewsDialog
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.button.MaterialButton
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens every dialog, photographs it, and measures it for the two ways a dialog goes wrong on a screen it was not
 * drawn for: a button squeezed until its label wraps or is cut, and content that runs past the dialog's edge with
 * no way to scroll to it.
 *
 * The pictures are for the eye and the measurements are the test. `tools/Capture-DialogTour.ps1` runs this once per
 * screen size, font size and language, each under its own `profile` argument, and pulls the pictures into one
 * contact sheet per profile. What the measurements found is also written next to them as `problems.txt`.
 *
 * The dialogs with a builder of their own are opened through it. The confirmations written inline in a screen
 * cannot be reached without the state that raises them - an entry in the trash, a certificate nobody signed - so
 * those are rebuilt here from the same strings, which is what decides whether their buttons fit.
 */
@RunWith(AndroidJUnit4::class)
class DialogTourTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val profile = InstrumentationRegistry.getArguments().getString("profile") ?: "default"
    private val output = File(app.filesDir, "$OUTPUT_DIR/$profile")
    private val problems = mutableListOf<String>()

    @Before
    fun clear() {
        output.deleteRecursively()
    }

    @Test
    fun everyDialogFitsItsScreen() {
        ActivityScenario.launch(OverviewActivity::class.java).use { scenario ->
            val driver = AppDriver(scenario)
            val camera = ScreenCamera(output, driver)
            dialogs().forEachIndexed { index, (name, open) ->
                val file = "%02d-%s".format(index + 1, name)
                scenario.onActivity { open(it) }
                driver.waitForDialog()
                camera.shoot(file, withDialog = true)
                AppDriver.onMain { problems += measure(checkNotNull(driver.dialogRoot())).map { "$file: $it" } }
                driver.closeDialog()
            }
        }
        output.mkdirs()
        File(output, "problems.txt").writeText(problems.joinToString("\n"))
        assertTrue("Dialogs that do not fit ($profile):\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    private fun dialogs(): List<Pair<String, (Activity) -> Unit>> =
        listOf(
            "appearance" to { a -> AppearanceDialog.show(a, ThemeMode.SYSTEM, ThemeSeedSource.SERVER) { _, _ -> } },
            "accent-colour" to { a -> AccentColorDialog.show(a, NEXTCLOUD_BLUE, NEXTCLOUD_BLUE) {} },
            "password-views" to
                { a ->
                    PasswordViewsDialog.show(a, PasswordViews.offered(PasswordView.entries), null, false) { _, _, _ -> }
                },
            "app-lock-set-up" to { a -> AppLockDialog.showSetUp(a, AppLockKind.PIN) { _, _ -> } },
            "hint-words" to
                { a ->
                    AutofillHintWordsDialog.show(a, listOf("user", "login", "email"), listOf("pass", "pwd")) { _, _ -> }
                },
            "blocked-apps" to
                { a ->
                    AutofillBlockedAppsDialog.show(
                        a,
                        (1..SAMPLE_ROWS).map { AutofillBlockedAppsDialog.BlockedApp("com.example.app$it", "App $it", null) },
                        setOf("com.example.app2"),
                    ) {}
                },
            "remembered" to
                { a ->
                    AutofillRememberedDialog.show(
                        a,
                        (1..SAMPLE_ROWS).map {
                            AutofillRememberedDialog.Remembered("key$it", "example$it.com", "Entry $it", "query", null)
                        },
                    ) {}
                },
            "remembered-empty" to { a -> AutofillRememberedDialog.show(a, emptyList()) {} },
            "chrome-autofill" to { a -> ChromeAutofillDialog.show(a) },
            "tag-picker" to
                { a ->
                    val tags =
                        listOf("Arbeit" to "#d93025", "Privat" to "#188038", "Banken und Versicherungen" to "#0082c9")
                            .mapIndexed { index, (name, color) -> Tag(id = "tag$index", label = name, color = color) }
                    TagPicker(a, { tags }).show(listOf("tag1")) {}
                },
            "entry-chooser" to
                { a ->
                    val entries =
                        listOf(
                                "Banken und Versicherungen Gemeinschaftskonto" to "familie.mustermann@example.org",
                                "Example" to "erin",
                                "Example (Arbeit)" to "",
                            )
                            .mapIndexed { index, (label, user) -> Password(id = "entry$index", label = label, username = user) }
                    EntryChooser.show(
                        a,
                        FaviconBinder(FaviconStore(EncryptedFileManager(a)), MainScope()),
                        R.string.save_login_title,
                        a.getString(R.string.save_login_message, "example.org", "erin"),
                        entries,
                        others = entries,
                        onCancelled = {},
                    ) {}
                },
            "passkey-delete" to
                { a ->
                    AppDialog(a)
                        .title(R.string.passkey_delete_title)
                        .message(a.getString(R.string.passkey_delete_message, "example.org", "erin"))
                        .button(R.string.cancel)
                        .button(R.string.passkey_delete_confirm, destructive = true)
                        .showCompact()
                },
            // From here on, the confirmations written inline in the screens, rebuilt from their strings.
            "app-lock-current" to
                { a ->
                    AppDialog(a)
                        .title(R.string.app_lock)
                        .message(R.string.app_lock_current_pin)
                        .button(R.string.cancel)
                        .button(R.string.app_lock_turn_off, destructive = true)
                        .button(R.string.app_lock_change)
                        .showCompact()
                },
            "trash-entry" to
                { a ->
                    AppDialog(a)
                        .title(R.string.password_view_trash)
                        .message(a.getString(R.string.trash_entry_question, SAMPLE_LABEL))
                        .button(R.string.cancel)
                        .button(R.string.trash_delete_for_good, destructive = true)
                        .button(R.string.trash_restore)
                        .showCompact()
                },
            "unsaved-login" to
                { a ->
                    AppDialog(a)
                        .title(R.string.unsaved_login)
                        .message(a.getString(R.string.unsaved_login_explanation, SAMPLE_LABEL))
                        .button(R.string.discard, destructive = true)
                        .button(R.string.review)
                        .showCompact()
                },
            "untrusted-certificate" to
                { a ->
                    AppDialog(a)
                        .title(R.string.untrusted_certificate)
                        .message(LONG_MESSAGE)
                        .button(R.string.cancel)
                        .button(R.string.trust_certificate)
                        .showCompact()
                },
            "forgot-lock" to question(R.string.app_lock_forgot, R.string.app_lock_forgot_explanation, R.string.logout),
            "clear-storage" to
                question(R.string.clear_offline_storage, R.string.clear_offline_storage_confirmation, R.string.clear),
            "forget-passphrase" to question(null, R.string.forget_e2e_passphrase_confirmation, R.string.forget),
            "sign-in-again" to
                { a ->
                    AppDialog(a)
                        .title(R.string.sign_in_again)
                        .message(R.string.sign_in_again_explanation)
                        .button(R.string.got_it)
                        .showCompact()
                },
            "donation-thanks" to
                { a ->
                    AppDialog(a)
                        .title(R.string.donation_thanks_title)
                        .message(R.string.donation_thanks_message)
                        .button(R.string.close)
                        .showCompact()
                },
            "exit" to question(null, R.string.exit_app_confirmation, R.string.yes),
        )

    /** The shape most confirmations share: a question, a way out, and the answer that does the damage. */
    private fun question(title: Int?, message: Int, answer: Int): (Activity) -> Unit = { a ->
        AppDialog(a)
            .apply { if (title != null) title(title) }
            .message(message)
            .button(R.string.cancel)
            .button(answer, destructive = true)
            .showCompact()
    }

    /** What is wrong with the dialog as laid out, in words; empty when nothing is. */
    private fun measure(root: View): List<String> {
        val found = mutableListOf<String>()
        val display = root.resources.displayMetrics
        if (root.width > display.widthPixels || root.height > display.heightPixels) {
            found += "the dialog (${root.width}x${root.height}) is larger than the screen"
        }
        val rootBottom = bottomOf(root)
        allViews(root).filterIsInstance<MaterialButton>().filter { !it.text.isNullOrEmpty() && it.isShown }.forEach {
            val label = it.text
            val layout = it.layout
            when {
                layout == null -> found += "button \"$label\" was never laid out"
                layout.lineCount > 1 -> found += "button \"$label\" wraps onto ${layout.lineCount} lines"
                layout.getEllipsisCount(0) > 0 -> found += "button \"$label\" is cut short"
                bottomOf(it) > rootBottom -> found += "button \"$label\" is below the dialog's edge"
            }
        }
        allViews(root).filterIsInstance<TextView>().filter { it.isShown && it !is MaterialButton }.forEach {
            val layout = it.layout ?: return@forEach
            val inside = it.height - it.compoundPaddingTop - it.compoundPaddingBottom
            // A field scrolls its own text, so it only has to hold a line; anything else has to hold all of its text.
            val needed = if (it is EditText) it.lineHeight else layout.height
            if (inside < needed - SLACK_PX) found += "${describe(it)} is squeezed to ${inside}px of the ${needed}px it needs"
        }
        root.findViewById<ViewGroup>(R.id.app_dialog_content)?.let { host ->
            val hostBottom = bottomOf(host)
            allViews(host)
                .filter { it !is ViewGroup && it.isShown && bottomOf(it) > hostBottom && !insideScroller(it, host) }
                .forEach { found += "${describe(it)} runs past the content area and cannot be scrolled to" }
        }
        return found
    }

    private fun allViews(view: View): Sequence<View> =
        sequenceOf(view) + ((view as? ViewGroup)?.children?.flatMap(::allViews) ?: emptySequence())

    private fun bottomOf(view: View): Int = IntArray(2).also(view::getLocationOnScreen)[1] + view.height

    private fun insideScroller(view: View, host: View): Boolean {
        var parent = view.parent
        while (parent is View && parent !== host.parent) {
            if (parent is ScrollView || parent is NestedScrollView || parent is RecyclerView || parent is AbsListView) {
                return true
            }
            parent = parent.parent
        }
        return false
    }

    private fun describe(view: View): String =
        (view as? TextView)?.let { it.text.takeIf(CharSequence::isNotBlank) ?: it.hint }?.let {
            "\"${it.take(LABEL_LENGTH)}\""
        }
            ?: view.javaClass.simpleName

    private companion object {
        const val OUTPUT_DIR = "dialog-tour"
        const val NEXTCLOUD_BLUE = 0xFF0082C9.toInt()
        const val SAMPLE_ROWS = 14
        const val LABEL_LENGTH = 30
        const val SLACK_PX = 2
        const val SAMPLE_LABEL = "Mein Konto bei der Sparkasse"
        const val LONG_MESSAGE =
            "The certificate of cloud.example.com is not signed by an authority this device trusts.\n\n" +
                "SHA-256: 2C:02:73:AA:10:55:9E:41:7B:D0:63:0F:C8:21:5A:9D:E4:36:71:B2:0C:8F:44:19:A7:5E:D3:60:FB:12:BD:C0"
    }
}
