package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.app.Activity
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.updatePadding
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog

/** A language the app is translated into: its tag, and its name in that language. */
data class AppLanguage(val tag: String, val name: String)

/**
 * Picks the app's language, apart from the phone's.
 *
 * The choice is the system's own per-app language where there is one (Android 13 and later, where it can also be set
 * in the system settings and the two stay in step), and kept by AppCompat below that. Nothing of it is in the app's
 * own settings, so there is no second copy to disagree with the system's.
 *
 * A language is named in itself, not in the language the app is showing: somebody who landed in a language they
 * cannot read still finds their own.
 */
object LanguageDialog {
    /** In step with `res/xml/locales_config.xml` and the `values-*` folders. */
    val LANGUAGES = listOf(AppLanguage("en", "English"), AppLanguage("de", "Deutsch"))

    /** The language chosen for the app, or null while it follows the system. */
    fun chosen(): AppLanguage? = chosenAmong(AppCompatDelegate.getApplicationLocales().toLanguageTags())

    /**
     * The language [tags] stand for, as the system reports the choice, or null for none.
     *
     * The system may hand back a fuller tag than was set, with a region, so the language part is what is compared.
     */
    fun chosenAmong(tags: String): AppLanguage? {
        val first = tags.substringBefore(',').substringBefore('-').lowercase()
        return LANGUAGES.firstOrNull { it.tag == first }
    }

    fun show(activity: Activity) {
        val dialog = AppDialog(activity).title(R.string.language_setting)
        val context = dialog.context
        val labels = listOf(context.getString(R.string.appearance_mode_system)) + LANGUAGES.map { it.name }
        val current = chosen()?.let { LANGUAGES.indexOf(it) + 1 } ?: 0
        val group = AppearanceDialog.radioGroup(context, labels, current)
        dialog
            .scrollingContent(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    val side = context.resources.getDimensionPixelSize(R.dimen.spacing_horizontal)
                    updatePadding(left = side, right = side)
                    addView(group)
                }
            )
            .button(R.string.cancel)
            .button(R.string.save) {
                val picked = LANGUAGES.getOrNull(group.checkedRadioButtonId - 1)
                if (picked == chosen()) return@button
                // Recreates the screens that are open, in the new language.
                AppCompatDelegate.setApplicationLocales(
                    if (picked == null) LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(picked.tag)
                )
            }
            .showCompact()
    }
}
