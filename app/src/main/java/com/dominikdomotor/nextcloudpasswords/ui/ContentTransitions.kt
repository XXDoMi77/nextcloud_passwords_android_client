package com.dominikdomotor.nextcloudpasswords.ui

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.AnimationUtils
import com.dominikdomotor.nextcloudpasswords.R

/**
 * Movement for content that changes in place, where no fragment or activity transition applies.
 *
 * Two kinds, chosen by what the change means: stepping through a hierarchy slides sideways in the direction of travel,
 * the way the tabs do, and swapping one thing for another in the same spot fades. Both only animate what arrives - the
 * old content is already gone by the time they run - so nothing waits on an animation and a second change mid-way
 * simply restarts it.
 */
private const val SLIDE_FRACTION = 0.2f
private const val FADE_MILLIS = 150L

/** Content one level deeper ([forwards]) arrives from the end, content one level up from the start. */
fun View.slideInAsNewLevel(forwards: Boolean) {
    animate().cancel()
    if (!ValueAnimator.areAnimatorsEnabled() || width == 0) {
        settle()
        return
    }
    val towardsEnd = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
    translationX = width * SLIDE_FRACTION * towardsEnd * if (forwards) 1 else -1
    alpha = 0f
    animate()
        .translationX(0f)
        .alpha(1f)
        .setDuration(resources.getInteger(R.integer.tab_transition_millis).toLong())
        .setInterpolator(AnimationUtils.loadInterpolator(context, R.interpolator.emphasized))
        .withEndAction(::settle)
}

/** Content that replaces something else where it stood. */
fun View.fadeInAsReplacement() {
    animate().cancel()
    if (!ValueAnimator.areAnimatorsEnabled()) {
        settle()
        return
    }
    alpha = 0f
    animate().alpha(1f).setDuration(FADE_MILLIS).setInterpolator(null).withEndAction(::settle)
}

private fun View.settle() {
    translationX = 0f
    alpha = 1f
}
