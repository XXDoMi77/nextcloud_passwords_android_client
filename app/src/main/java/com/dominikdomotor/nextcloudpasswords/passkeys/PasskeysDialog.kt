package com.dominikdomotor.nextcloudpasswords.passkeys

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.color.MaterialColors
import java.text.DateFormat
import java.util.Date

/**
 * The account's passkeys: which site, which account, since when, and a way to delete one.
 *
 * A passkey is otherwise invisible. It is made in a sheet the system shows over a browser and used the same way,
 * so without this list there would be no telling what is stored here.
 */
object PasskeysDialog {
    /**
     * @param delete takes the passkey off its entry and reports whether the server went along; the entry is the
     *   caller's to change, with the scope it runs such things in
     */
    fun show(
        activity: Activity,
        store: PasskeyStore,
        delete: (Passkey, done: (deleted: Boolean) -> Unit) -> Unit,
        onChanged: () -> Unit,
    ) {
        val dialog = AppDialog(activity).title(R.string.passkeys)
        val passkeys = store.all().sortedWith(compareBy({ it.rpId }, { it.userName }))
        val list =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(note(activity, if (passkeys.isEmpty()) R.string.passkeys_empty else R.string.passkeys_local_only))
            }
        passkeys.forEach { passkey ->
            list.addView(
                row(activity, passkey) {
                    confirmDelete(activity, passkey) {
                        delete(passkey) { deleted ->
                            if (deleted) {
                                onChanged()
                                dialog.dismiss()
                                show(activity, store, delete, onChanged)
                            } else {
                                AppDialog(activity)
                                    .title(R.string.passkey_delete_title)
                                    .message(R.string.passkey_delete_failed)
                                    .button(R.string.close)
                                    .showCompact()
                            }
                        }
                    }
                }
            )
        }
        dialog.scrollingContent(list).button(R.string.close).showCompact()
    }

    private fun confirmDelete(activity: Activity, passkey: Passkey, delete: () -> Unit) {
        AppDialog(activity)
            .title(R.string.passkey_delete_title)
            .message(activity.getString(R.string.passkey_delete_message, passkey.rpId, account(passkey)))
            .button(R.string.cancel)
            .button(R.string.passkey_delete_confirm, destructive = true) { delete() }
            .showCompact()
    }

    private fun row(activity: Activity, passkey: Passkey, onDelete: () -> Unit): LinearLayout {
        val resources = activity.resources
        val gap = resources.getDimensionPixelSize(R.dimen.spacing_horizontal)
        val target = resources.getDimensionPixelSize(R.dimen.touch_target_minimum)
        val texts =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                addView(
                    TextView(activity).apply {
                        text = passkey.rpId
                        textSize = TITLE_SIZE
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
                    }
                )
                addView(
                    TextView(activity).apply {
                        val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(passkey.created))
                        text = activity.getString(R.string.passkey_row_details, account(passkey), day)
                        textSize = DETAIL_SIZE
                        setTextColor(
                            MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)
                        )
                    }
                )
            }
        val delete =
            ImageButton(activity).apply {
                layoutParams = LinearLayout.LayoutParams(target, target)
                setImageResource(R.drawable.icon_delete_24)
                setBackgroundResource(
                    android.util.TypedValue()
                        .also { activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
                        .resourceId
                )
                setColorFilter(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
                contentDescription = activity.getString(R.string.passkey_delete_for, passkey.rpId, account(passkey))
                setOnClickListener { onDelete() }
            }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            setPadding(0, gap / 2, 0, gap / 2)
            addView(texts)
            addView(delete)
        }
    }

    private fun note(activity: Activity, text: Int) =
        TextView(activity).apply {
            setText(text)
            textSize = DETAIL_SIZE
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            val gap = resources.getDimensionPixelSize(R.dimen.spacing_horizontal)
            setPadding(0, 0, 0, gap / 2)
        }

    private fun account(passkey: Passkey) = passkey.userName.ifEmpty { passkey.userDisplayName }

    private const val TITLE_SIZE = 16f
    private const val DETAIL_SIZE = 14f
}
