package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.content.Context
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.ui.label

/**
 * Two sets of settings side by side, in the words of the settings screen.
 *
 * For the question of whose settings count, a device's or the server's: the answer replaces one set with the
 * other, so what would change, and from what to what, is shown before it is given. A row of the screen is one
 * line here, however many stored values are behind it.
 */
object SettingsDifferences {
    /** One row of the settings screen that the two sets disagree on. */
    data class Difference(val name: String, val here: String, val there: String)

    private class Row(val name: Int, val values: (Settings) -> Any, val show: (Context, Settings) -> String)

    private fun switch(name: Int, value: (Settings) -> Boolean) =
        Row(name, value) { context, settings ->
            context.getString(if (value(settings)) R.string.setting_on else R.string.setting_off)
        }

    private fun text(name: Int, value: (Settings) -> Any) = Row(name, value) { _, settings -> value(settings).toString() }

    private fun count(name: Int, plural: Int, value: (Settings) -> List<String>) =
        Row(name, value) { context, settings ->
            value(settings).size.let { context.resources.getQuantityString(plural, it, it) }
        }

    private val ROWS =
        listOf(
            switch(R.string.inline_autofill_suggestions) { it.inlineAutofillSuggestions },
            switch(R.string.manual_autofill_fallback) { it.autofillManualFallback },
            switch(R.string.autofill_related_sites) { it.autofillMatchRelatedSites },
            count(R.string.autofill_blocked_apps, R.plurals.setting_app_count) { it.autofillBlockedApps },
            count(R.string.autofill_hint_words, R.plurals.setting_word_count) {
                it.autofillUsernameWords + it.autofillPasswordWords
            },
            text(R.string.password_length) { it.passwordLength },
            text(R.string.include_symbols) { it.includedSymbolsQuantity },
            text(R.string.included_symbol_characters) { it.includedSymbols },
            switch(R.string.exclude_similar_characters) { it.excludeSimilarCharacters },
            text(R.string.similar_characters) { it.similarCharacters },
            Row(R.string.theme_setting, { it.themeMode to it.themeSeedSource }) { context, settings ->
                val (mode, source) = AppearanceDialog.summaryFor(settings.themeMode, settings.themeSeedSource)
                context.getString(R.string.theme_setting_description, context.getString(mode), context.getString(source))
            },
            Row(R.string.accent_colour, { it.accentColorOverride }) { context, settings ->
                settings.accentColorOverride.ifEmpty { context.getString(R.string.accent_colour_from_server) }
            },
            switch(R.string.tinted_text) { it.tintedText },
            Row(
                R.string.password_views,
                { listOf(it.passwordViews, it.defaultPasswordView, it.passwordViewsAtTop, it.rememberPasswordView) },
                ::passwordViewsSummary,
            ),
            switch(R.string.floating_search) { it.floatingSearchButton },
            switch(R.string.expand_bottom_sheet) { it.expandBottomSheet },
            switch(R.string.animate_search_results) { it.animateSearchResults },
            switch(R.string.show_counts) { it.showCounts },
            switch(R.string.hide_passwords) { it.hidePasswords },
            switch(R.string.allow_screenshots) { it.allowScreenshots },
            switch(R.string.clear_clipboard) { it.clearClipboard },
            text(R.string.clipboard_delay) { it.clipboardClearSeconds },
            switch(R.string.tag_passkeys) { it.tagPasskeys },
        )

    /** The rows on which [here], this device's settings, and [there], the server's, differ. */
    fun between(context: Context, here: Settings, there: Settings): List<Difference> =
        ROWS.filter { it.values(here) != it.values(there) }
            .map { Difference(context.getString(it.name), it.show(context, here), it.show(context, there)) }

    /** The line under the views row: what is offered, where the list starts, and where the row sits. */
    fun passwordViewsSummary(context: Context, settings: Settings): String {
        val offered = PasswordViews.offered(settings.passwordViews) - PasswordView.ALL
        if (offered.isEmpty()) return context.getString(R.string.password_views_description_off)
        val start =
            if (settings.rememberPasswordView) context.getString(R.string.password_views_start_last_inline)
            else
                context.getString(
                    PasswordViews.showing(offered + PasswordView.ALL, null, settings.defaultPasswordView).label
                )
        return context.getString(
            if (settings.passwordViewsAtTop) R.string.password_views_description_top
            else R.string.password_views_description_bottom,
            offered.joinToString { context.getString(it.label) },
            start,
        )
    }
}
