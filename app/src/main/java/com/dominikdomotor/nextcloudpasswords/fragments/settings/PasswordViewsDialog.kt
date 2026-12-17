package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.app.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioGroup
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.updatePadding
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.label

/**
 * Chooses the views the password list offers, the one it starts on, and where their row sits.
 *
 * One dialog for the three because they depend on each other: the list cannot start on a view that is not offered,
  * and where the row sits means nothing when there is no row.
 *
 * The view to start on is null for "the one used last", which is the first choice in its group.
 */
object PasswordViewsDialog {
    fun show(
        activity: Activity,
        offered: List<PasswordView>,
        start: PasswordView?,
        atTop: Boolean,
        onChosen: (offered: List<PasswordView>, start: PasswordView?, atTop: Boolean) -> Unit,
    ) {
        val dialog = AppDialog(activity).title(R.string.password_views)
        val context = dialog.context
        val all = PasswordView.entries.toList()
        val boxes = mutableMapOf<PasswordView, AppCompatCheckBox>()
        lateinit var startGroup: RadioGroup
        lateinit var positionGroup: RadioGroup

        dialog.scrollingContent(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                updatePadding(
                    left = context.resources.getDimensionPixelSize(R.dimen.spacing_horizontal),
                    right = context.resources.getDimensionPixelSize(R.dimen.spacing_horizontal),
                )
                addView(AppearanceDialog.heading(context, R.string.password_views_offer))
                PasswordViews.OPTIONAL.forEach { view ->
                    val box =
                        AppCompatCheckBox(context).apply {
                            setText(view.label)
                            isChecked = view in offered
                            minHeight = resources.getDimensionPixelSize(R.dimen.touch_target_minimum)
                            layoutParams =
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                        }
                    boxes[view] = box
                    addView(box)
                }
                addView(AppearanceDialog.heading(context, R.string.password_views_start))
                startGroup =
                    AppearanceDialog.radioGroup(
                        context,
                        listOf(context.getString(R.string.password_views_start_last)) +
                            all.map { context.getString(it.label) },
                        if (start == null) START_LAST else all.indexOf(start) + 1,
                    )
                addView(startGroup)
                addView(AppearanceDialog.heading(context, R.string.password_views_position))
                positionGroup =
                    AppearanceDialog.radioGroup(
                        context,
                        listOf(
                            context.getString(R.string.password_views_position_bottom),
                            context.getString(R.string.password_views_position_top),
                        ),
                        if (atTop) POSITION_TOP else POSITION_BOTTOM,
                    )
                addView(positionGroup)
            }
        )

        dialog
            .button(R.string.cancel)
            .button(R.string.save) {
                val chosen = PasswordViews.OPTIONAL.filter { boxes.getValue(it).isChecked }
                val picked = startGroup.checkedRadioButtonId
                val wanted = if (picked == START_LAST) null else all.getOrElse(picked - 1) { PasswordView.ALL }
                onChosen(
                    chosen,
                    // A view that is not offered cannot be started on; everything always can.
                    wanted?.let { view -> view.takeIf { it == PasswordView.ALL || it in chosen } ?: PasswordView.ALL },
                    positionGroup.checkedRadioButtonId == POSITION_TOP,
                )
            }
            .show()
    }

    private const val START_LAST = 0
    private const val POSITION_BOTTOM = 0
    private const val POSITION_TOP = 1
}
