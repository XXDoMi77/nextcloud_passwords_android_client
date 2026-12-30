package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.google.android.material.textfield.TextInputLayout
import java.text.Normalizer

/**
 * Narrows the settings list to the rows that match what was typed.
 *
 * A row is searched by everything a person might remember it by: its title, its description, the heading it sits
 * under, and a few extra words kept in the row's tag for the things the visible text does not say - "fingerprint" for
 * the biometrics switch, "dark" for the theme. The list is a plain column of headings and rows, so that is also how it
 * is read: a heading is a direct child that is a text view, and everything up to the next heading belongs to it.
 */
class SettingsSearch(
    private val list: ViewGroup,
    private val emptyView: TextView,
    /** A child of the list that is neither a heading nor a row: the button that opens the search. */
    private val skippedId: Int,
    /** Text views that show a value, not a name: a count of passwords is not what "passwords" is searched for. */
    private val valueIds: Set<Int> = emptySet(),
    private val emptyText: (String) -> String,
) {
    /** Only what this search hid, so rows the screen itself keeps hidden are not brought back by clearing it. */
    private val hiddenBySearch = mutableSetOf<View>()

    fun apply(query: String) {
        hiddenBySearch.forEach { it.visibility = View.VISIBLE }
        hiddenBySearch.clear()

        val words = wordsOf(query)
        if (words.isEmpty()) {
            emptyView.visibility = View.GONE
            return
        }

        var heading: TextView? = null
        var headingHasMatch = false
        var anyMatch = false
        fun closeSection() {
            heading?.takeIf { !headingHasMatch }?.let(::hide)
        }
        for (index in 0 until list.childCount) {
            val child = list.getChildAt(index)
            if (child.id == skippedId) continue
            if (child is TextView) {
                closeSection()
                heading = child
                headingHasMatch = false
                continue
            }
            if (child.visibility != View.VISIBLE) continue
            if (matches(textOf(child) + " " + heading?.text, words)) {
                headingHasMatch = true
                anyMatch = true
            } else {
                hide(child)
            }
        }
        closeSection()

        emptyView.visibility = if (anyMatch) View.GONE else View.VISIBLE
        if (!anyMatch) emptyView.text = emptyText(query.trim())
    }

    private fun hide(view: View) {
        view.visibility = View.GONE
        hiddenBySearch += view
    }

    /** Every piece of text in the row, plus its keywords. Field contents are left out: they are values, not names. */
    private fun textOf(row: View): String = buildString {
        fun collect(view: View) {
            (view.tag as? CharSequence)?.let { append(it).append(' ') }
            when (view) {
                is TextInputLayout -> append(view.hint ?: "").append(' ')
                is EditText -> Unit
                is TextView -> if (view.id !in valueIds) append(view.text).append(' ')
                is ViewGroup -> for (index in 0 until view.childCount) collect(view.getChildAt(index))
            }
        }
        collect(row)
    }

    companion object {
        /** Lower case and without accents, so "ausfullen" finds "ausfüllen". */
        fun normalize(text: CharSequence): String =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

        fun wordsOf(query: String): List<String> = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

        /** Every word has to appear somewhere; the order and the place do not matter. */
        fun matches(text: CharSequence, words: List<String>): Boolean {
            val haystack = normalize(text)
            return words.all { it in haystack }
        }
    }
}
