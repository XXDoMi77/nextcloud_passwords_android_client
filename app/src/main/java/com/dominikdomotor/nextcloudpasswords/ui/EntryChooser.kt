package com.dominikdomotor.nextcloudpasswords.ui

import androidx.core.widget.doAfterTextChanged
import androidx.annotation.DrawableRes
import android.widget.EditText
import android.text.InputType
import android.content.Context
import android.app.Activity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors

/**
 * Asks which of a site's entries something belongs to, or whether it gets an entry of its own.
 *
 * The rows are the password list's, with its favicon, name and user name, so the entries are recognised at a
 * glance; they sit in one grouped block like the other pick lists. The copy buttons are left out: here a row is
 * something to choose, and one tap chooses it. "New entry" is always the last row.
 */
object EntryChooser {
    /**
     * @param entries the entries to choose from, the likeliest first
     * @param others every other entry that could be chosen, reached through "Search all entries": the one that is
     *   meant may have been saved without an address, or under one that does not look like this site's
     * @param onCancelled the dialog went away without an answer
     * @param onChosen the entry picked, or null for a new one
     */
    fun show(
        activity: Activity,
        favicons: FaviconBinder,
        @StringRes title: Int,
        message: String,
        entries: List<Password>,
        others: List<Password>,
        onCancelled: () -> Unit,
        onChosen: (Password?) -> Unit,
    ) {
        val dialog = AppDialog(activity)
        val context = dialog.context
        var answered = false
        val choose = { entry: Password? ->
            answered = true
            dialog.dismiss()
            onChosen(entry)
        }
        val content =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(message(context, message))
                val rows =
                    entries.map { entry -> entryRow(activity, this, favicons, entry).onClick { choose(entry) } } +
                        listOfNotNull(
                            actionRow(activity, this, R.string.entry_chooser_search, R.drawable.icon_search_24)
                                .onClick {
                                    answered = true
                                    dialog.dismiss()
                                    // Leaving the search without a pick is a step back, not an answer.
                                    search(activity, favicons, title, others, onChosen) {
                                        show(activity, favicons, title, message, entries, others, onCancelled, onChosen)
                                    }
                                }
                                .takeIf { others.isNotEmpty() },
                            actionRow(activity, this, R.string.entry_chooser_new, R.drawable.icon_add_24).onClick {
                                choose(null)
                            },
                        )
                addGroup(rows)
            }
        dialog
            .title(title)
            .scrollingContent(content)
            .button(R.string.cancel)
            .onDismiss { if (!answered) onCancelled() }
            .showCompact()
    }

    /** Puts [message] and under it [entry], as the one row of a block, into [content]: an entry to see, not to pick. */
    fun showEntry(activity: Activity, content: LinearLayout, favicons: FaviconBinder, message: String, entry: Password) {
        content.addView(message(content.context, message))
        content.addGroup(listOf(entryRow(activity, content, favicons, entry)))
    }

    /** Every entry in [all], narrowed by what is typed: by name, user name or address. */
    private fun search(
        activity: Activity,
        favicons: FaviconBinder,
        @StringRes title: Int,
        all: List<Password>,
        onChosen: (Password?) -> Unit,
        back: () -> Unit,
    ) {
        val dialog = AppDialog(activity)
        val context = dialog.context
        var answered = false
        val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val sorted = all.sortedBy { it.label.lowercase() }
        fun render(query: String) {
            results.removeAllViews()
            val matching =
                sorted
                    .filter { entry ->
                        query.isBlank() ||
                            listOf(entry.label, entry.username, entry.url).any { it.contains(query.trim(), ignoreCase = true) }
                    }
                    .take(SEARCH_ROWS)
            results.addGroup(
                matching.map { entry ->
                    entryRow(activity, results, favicons, entry).onClick {
                        answered = true
                        dialog.dismiss()
                        onChosen(entry)
                    }
                }
            )
        }
        val field =
            EditText(context).apply {
                setHint(R.string.entry_chooser_search_hint)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                isSingleLine = true
                doAfterTextChanged { render(it?.toString().orEmpty()) }
            }
        render("")
        dialog
            .title(title)
            .scrollingContent(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(field)
                    addView(results)
                }
            )
            .button(R.string.entry_chooser_back)
            .onDismiss { if (!answered) back() }
            .showCompact()
    }

    private fun message(context: Context, message: String) =
        TextView(context).apply {
            text = message
            textSize = MESSAGE_TEXT_SIZE
            setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurface))
            setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.spacing_horizontal) / 2)
        }

    /** Adds [rows] as one grouped block: rounded at its ends, a hair apart. */
    private fun LinearLayout.addGroup(rows: List<View>) {
        val gap = resources.getDimensionPixelSize(R.dimen.list_group_gap)
        rows.forEachIndexed { position, row ->
            // The click listener is set already; a background set after it keeps it.
            ListGroupBackground.apply(row, position, rows.size)
            addView(row)
            if (position > 0) (row.layoutParams as LinearLayout.LayoutParams).topMargin = gap
        }
    }

    private fun View.onClick(action: () -> Unit): View = apply { setOnClickListener { action() } }

    private fun entryRow(activity: Activity, parent: LinearLayout, favicons: FaviconBinder, entry: Password): View =
        row(activity, parent, entry.label, entry.username) { favicons.bind(it, entry.id) }

    private fun actionRow(activity: Activity, parent: LinearLayout, @StringRes label: Int, @DrawableRes icon: Int): View =
        row(activity, parent, activity.getString(label), "") { view ->
            view.setImageResource(icon)
            view.setColorFilter(MaterialColors.getColor(view, MaterialR.attr.colorOnSecondaryContainer))
        }

    private fun row(
        activity: Activity,
        parent: LinearLayout,
        label: String,
        username: String,
        icon: (ImageView) -> Unit,
    ): View =
        activity.layoutInflater.inflate(R.layout.password_overview_item, parent, false).apply {
            val inset = resources.getDimensionPixelSize(R.dimen.spacing_group_horizontal)
            setPadding(inset, 0, inset, 0)
            val onContainer = MaterialColors.getColor(this, MaterialR.attr.colorOnSecondaryContainer)
            findViewById<TextView>(R.id.textview_password_label).apply {
                text = label
                setTextColor(onContainer)
            }
            findViewById<TextView>(R.id.textview_username).apply {
                text = username
                setTextColor(onContainer)
            }
            findViewById<View>(R.id.imagebutton_copy_password).visibility = View.GONE
            findViewById<View>(R.id.imagebutton_copy_username).visibility = View.GONE
            icon(findViewById(R.id.imageview_password_listview_item))
        }

    private const val MESSAGE_TEXT_SIZE = 16f

    /** As many as can be looked through; past that, typing is the way to the one that is meant. */
    private const val SEARCH_ROWS = 40
}
