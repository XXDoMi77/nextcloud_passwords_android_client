package com.dominikdomotor.nextcloudpasswords.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import kotlin.math.sin
import kotlin.random.Random

/**
 * Coloured paper falling over whatever is on screen, for as long as there is something to celebrate: it keeps falling
 * until [stop], then fades and removes itself. Touches pass through.
 */
class ConfettiView(context: Context) : View(context) {
    private class Piece(
        val x: Float,
        val delay: Float,
        val speed: Float,
        val sway: Float,
        val size: Float,
        val spin: Float,
        val color: Int,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val pieces =
        List(PIECES) {
            Piece(
                x = Random.nextFloat(),
                delay = Random.nextFloat() * 0.35f,
                speed = 0.8f + Random.nextFloat() * 0.6f,
                sway = (8 + Random.nextInt(20)) * density,
                size = (5 + Random.nextInt(6)) * density,
                spin = 360f * (1 + Random.nextInt(4)),
                color = COLORS[it % COLORS.size],
            )
        }
    /** How many times the fastest piece could have crossed the screen so far; it only ever grows. */
    private var elapsed = 0f

    private val animator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FALL_MILLIS
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            var falls = 0
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationRepeat(animation: Animator) {
                        falls++
                    }
                }
            )
            addUpdateListener {
                elapsed = falls + it.animatedValue as Float
                invalidate()
            }
        }

    /** Lets the paper fade out where it is, and takes the view away. Safe to call more than once. */
    fun stop() {
        animate().alpha(0f).setDuration(FADE_MILLIS).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        for (piece in pieces) {
            // Each piece starts above the screen after its own delay, and starts over from there once it has fallen.
            val fallen = (elapsed - piece.delay) * piece.speed
            if (fallen <= 0f) continue
            val t = fallen % 1f
            val x = piece.x * width + sin(t * 9f + piece.x * 6f) * piece.sway
            val y = t * (height + piece.size * 2) - piece.size
            paint.color = piece.color
            canvas.save()
            canvas.rotate(fallen * piece.spin, x, y)
            canvas.drawRect(x - piece.size / 2, y - piece.size / 4, x + piece.size / 2, y + piece.size / 4, paint)
            canvas.restore()
        }
    }

    companion object {
        private const val PIECES = 90
        private const val FALL_MILLIS = 3200L
        private const val FADE_MILLIS = 600L
        private val COLORS =
            intArrayOf(0xFF0082C9.toInt(), 0xFFFFC107.toInt(), 0xFFE91E63.toInt(), 0xFF4CAF50.toInt(), 0xFFFF7043.toInt())

        /** Lays the confetti over the whole window of [activity]; the caller says when it is enough. */
        fun celebrate(activity: Activity): ConfettiView? {
            val host = activity.window.decorView as? ViewGroup ?: return null
            return ConfettiView(activity).also {
                host.addView(
                    it,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
        }
    }
}
