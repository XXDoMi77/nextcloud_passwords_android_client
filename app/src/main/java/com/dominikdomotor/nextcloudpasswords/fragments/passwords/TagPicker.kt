package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.graphics.toColorInt
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyTag
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** What can be done to the account's tags from the picker. Each calls `done` once the server has taken it. */
interface TagChanges {
    fun createTag(label: String, color: String, done: () -> Unit)

    fun updateTag(tag: Tag, label: String, color: String, done: () -> Unit)

    fun deleteTag(tag: Tag, done: () -> Unit)
}

/**
 * Chooses the tags of a password from the tags the account has, and is where those tags are made and changed.
 *
 * Every tag is a box to tick, with a dot in the tag's own colour, because a password can carry several and the
 * colours are how the web client tells them apart. With [changes], a pencil beside each opens it for a new name
 * or colour or to delete it, and a button under the list makes a new one.
 */
class TagPicker(
    private val activity: Activity,
    private val tags: () -> List<Tag>,
    private val changes: TagChanges? = null,
) {
    /** Whether there is anything to show a field for: a tag to choose, or the means to make the first one. */
    val canChoose: Boolean
        get() = changes != null || tags().isNotEmpty()

    /** The names of the tags with [ids], in the order the account lists them, for showing in a field. */
    fun names(ids: List<String>): String =
        tags().filter { it.id in ids }.joinToString(", ") { it.label }.ifEmpty { activity.getString(R.string.tags_none) }

    fun show(selected: List<String>, onChosen: (ids: List<String>) -> Unit) {
        val dialog = AppDialog(activity).title(R.string.password_view_tags)
        val context = dialog.context
        val ticked = selected.toMutableSet()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun render() {
            list.removeAllViews()
            tags().forEach { tag -> list.addView(row(context, tag, ticked) { edit(tag, ticked, ::render) }) }
            if (changes != null) {
                val add = LayoutInflater.from(context).inflate(R.layout.custom_field_add_button, list, false)
                (add as MaterialButton).setText(R.string.tag_new)
                (add.layoutParams as ViewGroup.MarginLayoutParams).marginStart = 0
                add.setOnClickListener { edit(null, ticked, ::render) }
                list.addView(add)
            }
        }
        render()
        dialog
            .scrollingContent(list)
            .button(R.string.cancel)
            .button(R.string.save) { onChosen(tags().filter { it.id in ticked }.map { it.id }) }
            .showCompact()
    }

    private fun row(context: Context, tag: Tag, ticked: MutableSet<String>, onEdit: () -> Unit): View {
        val dot = context.resources.getDimensionPixelSize(R.dimen.tag_dot)
        val target = context.resources.getDimensionPixelSize(R.dimen.touch_target_minimum)
        val box =
            AppCompatCheckBox(context).apply {
                text = tag.label
                isChecked = tag.id in ticked
                minHeight = target
                compoundDrawablePadding = dot
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, circle(colorOf(tag.color), dot), null)
                setOnCheckedChangeListener { _, checked -> if (checked) ticked += tag.id else ticked -= tag.id }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        // The tag the app keeps on entries with a passkey is not one to rename: the next sync would make another.
        if (changes == null || PasskeyTag.find(listOf(tag)) != null) return box.also {
            it.layoutParams =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val pencil =
            ImageButton(context).apply {
                setImageResource(R.drawable.icon_edit_24)
                setColorFilter(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
                background = null
                contentDescription = context.getString(R.string.tag_edit_named, tag.label)
                layoutParams = LinearLayout.LayoutParams(target, target)
                setOnClickListener { onEdit() }
            }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(box)
            addView(pencil)
        }
    }

    /** The dialog for a new tag, with a null [tag], or for changing or deleting an existing one. */
    private fun edit(tag: Tag?, ticked: MutableSet<String>, done: () -> Unit) {
        val changes = changes ?: return
        val dialog = AppDialog(activity).title(if (tag == null) R.string.tag_new else R.string.tag_edit)
        val context = dialog.context
        val content = LayoutInflater.from(context).inflate(R.layout.dialog_custom_field, null)
        val nameLayout = content.findViewById<TextInputLayout>(R.id.custom_field_name_layout)
        val name = content.findViewById<TextInputEditText>(R.id.custom_field_name)
        name.setText(tag?.label.orEmpty())
        var color = tag?.color?.lowercase()?.takeIf { it.isNotBlank() } ?: COLORS.first()
        content.findViewById<FrameLayout>(R.id.custom_field_types).addView(swatches(context, color) { color = it })

        if (tag != null) {
            dialog.button(R.string.tag_delete, destructive = true, dismissOnClick = false) {
                AppDialog(activity)
                    .message(activity.getString(R.string.tag_delete_question, tag.label))
                    .button(R.string.cancel)
                    .button(R.string.tag_delete, destructive = true) {
                        dialog.dismiss()
                        changes.deleteTag(tag) {
                            ticked -= tag.id
                            done()
                        }
                    }
                    .showCompact()
            }
        }
        dialog
            .scrollingContent(content)
            .button(R.string.cancel)
            .button(R.string.save, dismissOnClick = false) {
                val label = name.text.toString().trim()
                if (label.isEmpty()) {
                    nameLayout.error = activity.getString(R.string.tag_name_required)
                    return@button
                }
                dialog.dismiss()
                if (tag != null) {
                    changes.updateTag(tag, label, color, done)
                } else {
                    val before = tags().map { it.id }.toSet()
                    changes.createTag(label, color) {
                        // A tag made while choosing is one the password is meant to get.
                        ticked += tags().map { it.id }.filterNot { it in before }
                        done()
                    }
                }
            }
            .showCompact()
        if (tag == null) name.requestFocus()
    }

    /** The colours to choose from, [chosen] among them and marked; [onPick] is told of every other choice. */
    private fun swatches(context: Context, chosen: String, onPick: (String) -> Unit): View {
        val size = context.resources.getDimensionPixelSize(R.dimen.tag_swatch)
        val gap = context.resources.getDimensionPixelSize(R.dimen.spacing_group_horizontal)
        val ring = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        // A colour given on the web that is not one of these is kept, and offered first.
        val colors = if (chosen in COLORS) COLORS else listOf(chosen) + COLORS
        var current = chosen
        val views = mutableMapOf<String, View>()
        fun paint() =
            views.forEach { (color, view) ->
                view.background =
                    circle(colorOf(color), size).apply {
                        if (color == current) setStroke(size / RING_FRACTION, ring)
                    }
                view.isSelected = color == current
            }
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        colors.chunked(SWATCHES_PER_ROW).forEach { line ->
            grid.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    line.forEach { color ->
                        addView(
                            View(context).apply {
                                contentDescription = color
                                isClickable = true
                                isFocusable = true
                                layoutParams =
                                    LinearLayout.LayoutParams(size, size).apply { setMargins(0, gap, gap, 0) }
                                setOnClickListener {
                                    current = color
                                    onPick(color)
                                    paint()
                                }
                                views[color] = this
                            }
                        )
                    }
                }
            )
        }
        paint()
        return grid
    }

    private fun circle(color: Int, size: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setSize(size, size)
        }

    /** The colour written as [hex], or grey for one the server handed over in a form this cannot read. */
    private fun colorOf(hex: String): Int = runCatching { hex.toColorInt() }.getOrDefault(Color.GRAY)

    private companion object {
        /** Nextcloud's blue first, which is what a new tag starts with. */
        val COLORS =
            listOf(
                "#0082c9",
                "#1cafb0",
                "#46ba61",
                "#9bc53d",
                "#e9a800",
                "#e97c2c",
                "#d9363e",
                "#d6589f",
                "#8a5fbf",
                "#6e7781",
            )
        const val SWATCHES_PER_ROW = 5

        /** The ring round the chosen colour, as a part of the swatch's width. */
        const val RING_FRACTION = 8
    }
}
