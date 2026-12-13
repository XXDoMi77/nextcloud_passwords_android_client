package com.dominikdomotor.nextcloudpasswords.ui

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.color.MaterialColors

/**
 * The pill behind the selected tab's icon, drawn here so that it can be anywhere between two tabs.
 *
 * Material's own indicator belongs to one item and is either there or not, which is all a tap needs. A drag between
 * tabs wants it under way with the finger, so the bar's indicator is switched off and this one is drawn in its place:
 * the same colour and size, read from the bar before it is switched off, as the background of the row of items, which
 * puts it above the bar and below the icons.
 *
 * The icons and labels go with it. A tab's are in the selected colour or the plain one, which again is all a tap
 * needs; between two tabs each is coloured by how much of the pill it still has, so the one being left fades out as
 * the one being reached fades in, the weight of the label included.
 *
 * [position] is a tab index that may fall between two tabs, and between two tabs the pill is drawn out like a droplet
 * on its way from one to the other.
 */
class TabIndicator(private val bar: BottomNavigationView) {
    private val items = bar.getChildAt(0) as ViewGroup
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color =
                bar.itemActiveIndicatorColor?.defaultColor
                    ?: MaterialColors.getColor(bar, com.google.android.material.R.attr.colorSecondaryContainer)
        }
    private val pillWidth = bar.itemActiveIndicatorWidth.toFloat()
    private val pillHeight = bar.itemActiveIndicatorHeight.toFloat()
    private var animator: ValueAnimator? = null

    private val iconColours = bar.itemIconTintList
    private val labelColours = bar.itemTextColor

    /** Whether the items are wearing colours set here, which have to come off again once the pill is at rest. */
    private var coloured = false

    var position = 0f
        set(value) {
            field = value
            items.invalidate()
            colourItems()
        }

    init {
        bar.isItemActiveIndicatorEnabled = false
        // With its indicator off the bar falls back to the old press effect, a grey circle far larger than the tab.
        // The pill setting off for the pressed tab is the answer to a tap here.
        bar.itemRippleColor = null
        items.background = Pill()
    }

    /** Puts the pill under the tab at [index], sliding there from wherever it is when [animate] is set. */
    fun moveTo(index: Int, animate: Boolean) {
        animator?.cancel()
        if (!animate || !items.isLaidOut) {
            position = index.toFloat()
            return
        }
        animator =
            ValueAnimator.ofFloat(position, index.toFloat()).apply {
                duration = MOVE_MILLIS
                interpolator = DecelerateInterpolator()
                addUpdateListener { position = it.animatedValue as Float }
                start()
            }
    }

    /**
     * Colours each tab's icon and label by how close the pill is to it.
     *
     * At rest on a tab nothing is set and whatever was set comes off, so the bar's own colours, which know about the
     * selected tab and a pressed one, are what show.
     */
    private fun colourItems() {
        val resting = position == Math.rint(position.toDouble()).toFloat()
        if (resting && !coloured) return
        coloured = !resting
        for (index in 0 until items.childCount) {
            val item = items.getChildAt(index)
            val icon = item.findViewById<ImageView>(com.google.android.material.R.id.navigation_bar_item_icon_view)
            // The bar keeps two copies of each label, a plain one for a tab and a bold one for the selected tab,
            // and shows one of them. Between two tabs both are shown, each as far as the pill has it.
            val plain = item.findViewById<TextView>(com.google.android.material.R.id.navigation_bar_item_small_label_view)
            val bold = item.findViewById<TextView>(com.google.android.material.R.id.navigation_bar_item_large_label_view)
            val labels = listOfNotNull(plain, bold)
            if (resting) {
                icon?.clearColorFilter()
                labelColours?.let { colours -> labels.forEach { it.setTextColor(colours) } }
                labels.forEach { it.alpha = 1f }
                val selected = index == position.toInt()
                bold?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
                plain?.visibility = if (selected) View.INVISIBLE else View.VISIBLE
                continue
            }
            val share = (1 - kotlin.math.abs(position - index)).coerceIn(0f, 1f)
            iconColours?.let { icon?.setColorFilter(between(it, share)) }
            labelColours?.let { colours -> labels.forEach { it.setTextColor(between(colours, share)) } }
            labels.forEach { it.visibility = View.VISIBLE }
            bold?.alpha = share
            plain?.alpha = 1 - share
        }
    }

    /** The colour [share] of the way from a plain tab's to the selected tab's. */
    private fun between(colours: ColorStateList, share: Float): Int =
        ColorUtils.blendARGB(
            colours.getColorForState(intArrayOf(-android.R.attr.state_checked), colours.defaultColor),
            colours.getColorForState(intArrayOf(android.R.attr.state_checked), colours.defaultColor),
            share,
        )

    /** The middle of the icon of the tab at [index], in the coordinates of the row of items. */
    private fun iconCentre(index: Int): Pair<Float, Float>? {
        val item = items.getChildAt(index) ?: return null
        val icon = item.findViewById<View>(com.google.android.material.R.id.navigation_bar_item_icon_view) ?: item
        val bounds = Rect(0, 0, icon.width, icon.height)
        items.offsetDescendantRectToMyCoords(icon, bounds)
        return bounds.exactCenterX() to bounds.exactCenterY()
    }

    private inner class Pill : Drawable() {
        override fun draw(canvas: Canvas) {
            val last = items.childCount - 1
            if (last < 0) return
            val at = position.coerceIn(0f, last.toFloat())
            val from = at.toInt().coerceAtMost(last)
            val (fromX, fromY) = iconCentre(from) ?: return
            val (toX, toY) = iconCentre((from + 1).coerceAtMost(last)) ?: return
            val along = at - from
            // A droplet: the edge in front sets off quickly and the one behind catches up late, so the pill is
            // drawn out on the way and whole again on arrival. Written by position, not by direction, so it looks
            // the same going either way; and it is a little flatter the further it is stretched.
            val early = 1 - (1 - along) * (1 - along)
            val late = along * along
            val startX = fromX + (toX - fromX) * minOf(early, late)
            val endX = fromX + (toX - fromX) * maxOf(early, late)
            val left = minOf(startX, endX) - pillWidth / 2
            val right = maxOf(startX, endX) + pillWidth / 2
            val y = fromY + (toY - fromY) * along
            val height = pillHeight * (1 - FLATTEN * 2 * (early - late))
            canvas.drawRoundRect(left, y - height / 2, right, y + height / 2, height / 2, height / 2, paint)
        }

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private companion object {
        /** A tap's slide from one tab to another; the tabs themselves take about as long. */
        const val MOVE_MILLIS = 200L

        /** How much of its height the pill gives up when it is stretched the furthest, halfway between two tabs. */
        const val FLATTEN = 0.3f
    }
}
