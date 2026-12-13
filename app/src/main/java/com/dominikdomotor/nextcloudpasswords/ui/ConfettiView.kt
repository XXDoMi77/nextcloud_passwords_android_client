package com.dominikdomotor.nextcloudpasswords.ui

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

/** A short fall of coloured paper over whatever is on screen. Touches pass through, and it removes itself. */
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
    private var progress = 0f

    private val animator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION_MILLIS
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
                if (progress >= 1f) (parent as? ViewGroup)?.removeView(this@ConfettiView)
            }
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
            val t = ((progress - piece.delay) * piece.speed / (1f - piece.delay)).coerceIn(0f, 1.2f)
            if (t <= 0f) continue
            val x = piece.x * width + sin(t * 9f + piece.x * 6f) * piece.sway
            val y = t * (height + piece.size * 2) - piece.size
            paint.color = piece.color
            paint.alpha = (255 * (1f - (progress - 0.8f).coerceAtLeast(0f) * 5f)).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.rotate(t * piece.spin, x, y)
            canvas.drawRect(x - piece.size / 2, y - piece.size / 4, x + piece.size / 2, y + piece.size / 4, paint)
            canvas.restore()
        }
    }

    companion object {
        private const val PIECES = 90
        private const val DURATION_MILLIS = 3200L
        private val COLORS =
            intArrayOf(0xFF0082C9.toInt(), 0xFFFFC107.toInt(), 0xFFE91E63.toInt(), 0xFF4CAF50.toInt(), 0xFFFF7043.toInt())

        /** Lays the confetti over the whole window of [activity]. */
        fun celebrate(activity: Activity) {
            val host = activity.window.decorView as? ViewGroup ?: return
            host.addView(
                ConfettiView(activity),
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
        }
    }
}
