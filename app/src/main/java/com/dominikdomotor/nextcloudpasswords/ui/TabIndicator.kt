package com.dominikdomotor.nextcloudpasswords.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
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
 * [position] is a tab index that may fall between two tabs, and between two tabs the pill is drawn out like a droplet
 * on its way from one to the other.
 */
class TabIndicator(bar: BottomNavigationView) {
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

    var position = 0f
        set(value) {
            field = value
            items.invalidate()
        }

    init {
        bar.isItemActiveIndicatorEnabled = false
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
