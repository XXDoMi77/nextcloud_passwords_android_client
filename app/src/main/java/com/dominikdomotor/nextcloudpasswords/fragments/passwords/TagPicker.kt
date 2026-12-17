package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.graphics.toColorInt
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog

/**
 * Chooses the tags of a password from the tags the account has.
 *
 * Every tag is a box to tick, with a dot in the tag's own colour, because a password can carry several and the
 * colours are how the web client tells them apart.
 */
class TagPicker(private val activity: Activity, private val tags: () -> List<Tag>) {
    /** Whether the account has any tag to choose from. With none there is nothing to show a field for. */
    val hasTags: Boolean
        get() = tags().isNotEmpty()

    /** The names of the tags with [ids], in the order the account lists them, for showing in a field. */
    fun names(ids: List<String>): String =
        tags().filter { it.id in ids }.joinToString(", ") { it.label }.ifEmpty { activity.getString(R.string.tags_none) }

    fun show(selected: List<String>, onChosen: (ids: List<String>) -> Unit) {
        val available = tags()
        val dialog = AppDialog(activity).title(R.string.password_view_tags)
        val context = dialog.context
        val dot = context.resources.getDimensionPixelSize(R.dimen.tag_dot)
        val boxes =
            available.associateWith { tag ->
                AppCompatCheckBox(context).apply {
                    text = tag.label
                    isChecked = tag.id in selected
                    minHeight = resources.getDimensionPixelSize(R.dimen.touch_target_minimum)
                    compoundDrawablePadding = dot
                    setCompoundDrawablesRelativeWithIntrinsicBounds(
                        null,
                        null,
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(colorOf(tag))
                            setSize(dot, dot)
                        },
                        null,
                    )
                    layoutParams =
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
            }
        dialog
            .scrollingContent(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    boxes.values.forEach(::addView)
                }
            )
            .button(R.string.cancel)
            .button(R.string.save) { onChosen(available.filter { boxes.getValue(it).isChecked }.map { it.id }) }
            .showCompact()
    }

    /** The tag's colour, or grey for one the server handed over in a form this cannot read. */
    private fun colorOf(tag: Tag): Int = runCatching { tag.color.toColorInt() }.getOrDefault(Color.GRAY)
}
