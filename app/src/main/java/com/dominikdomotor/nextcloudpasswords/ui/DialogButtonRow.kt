package com.dominikdomotor.nextcloudpasswords.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.children
import com.dominikdomotor.nextcloudpasswords.R
import com.google.android.material.button.MaterialButton

/**
 * A dialog's buttons: side by side where they fit, one under the other where they do not.
 *
 * A plain horizontal row gives each button what it asks for until the width runs out, and the last one gets the
 * remainder. On a narrow phone, with a large font or in a language with longer words, that remainder is a sliver, and
 * the label is set one letter per line. So the row is measured first as if it had all the room in the world, and if
 * that is more than there is, it is laid out as a column of full-width buttons instead - the same thing the
 * platform's own alert dialog does.
 *
 * The order is kept, so the confirming button stays the one nearest the bottom corner.
 */
class DialogButtonRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            setStacked(wantedWidth() > available)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** What the buttons would take side by side, each as wide as its label on one line. */
    private fun wantedWidth(): Int {
        val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        return children
            .filter { it.visibility != View.GONE }
            .sumOf { child ->
                val margins = child.layoutParams as MarginLayoutParams
                // A spacer has no width of its own; a stacked button is as wide as the row, which says nothing.
                val width =
                    if (child is MaterialButton) {
                        child.measure(unbounded, unbounded)
                        child.measuredWidth
                    } else 0
                width + margins.leftMargin + margins.rightMargin
            }
    }

    private fun setStacked(stacked: Boolean) {
        if (stacked == (orientation == VERTICAL)) return
        orientation = if (stacked) VERTICAL else HORIZONTAL
        val margin = resources.getDimensionPixelSize(R.dimen.dialog_button_margin)
        children.filterIsInstance<MaterialButton>().forEach { button ->
            button.layoutParams =
                (button.layoutParams as LayoutParams).apply {
                    width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
                    // A button already draws itself inset from its own top and bottom. Side by side that is
                    // invisible; stacked, with the margin on top of it, the buttons stood too far apart.
                    topMargin = if (stacked) 0 else margin
                    bottomMargin = if (stacked) 0 else margin
                }
        }
    }
}
