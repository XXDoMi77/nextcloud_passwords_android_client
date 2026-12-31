package com.dominikdomotor.nextcloudpasswords.ui

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import kotlin.math.abs

/**
 * Dragging sideways from one tab to the next, with the tabs following the finger.
 *
 * The tabs are three fragments in one container, of which one is shown. A drag brings the neighbour's view in beside
 * the current one and moves the two together; letting go either finishes the move, and only then is the tab actually
 * changed, or lets them fall back. Nothing about how the tabs are hosted has to know: until the release this is two
 * views being slid about.
 *
 * It watches the touches from above rather than sitting in the view tree, because whichever list is under the finger
 * takes the touch first. Once a drag is clearly sideways the list is told the touch was cancelled, and the rest of the
 * gesture is kept here.
 *
 * @param host the container the tabs live in; a drag has to begin inside it
 * @param current the view of the tab that is showing
 * @param neighbour the view of the tab [steps] along from it (1 or -1), or null where the tabs end
 * @param commit makes that neighbour the showing tab, without an animation of its own
 * @param progress how far the drag towards the neighbour [steps] along has come, from 0 to 1, as it changes
 */
class TabSwipe(
    private val host: View,
    private val current: () -> View?,
    private val neighbour: (steps: Int) -> View?,
    private val commit: (steps: Int) -> Unit,
    private val progress: (steps: Int, fraction: Float) -> Unit = { _, _ -> },
) {
    private val configuration = ViewConfiguration.get(host.context)
    private val touchSlop = configuration.scaledTouchSlop
    private val flingVelocity = configuration.scaledMinimumFlingVelocity * FLING_FACTOR

    private var downX = 0f
    private var downY = 0f
    private var watching = false
    private var dragging = false
    private var settling = false
    private var previewing = false

    /** Where the drag was taken over, so the tabs do not jump by the distance it took to be sure. */
    private var dragOriginX = 0f
    private var steps = 0
    private var leaving: View? = null
    private var arriving: View? = null
    private var velocity: VelocityTracker? = null

    /**
     * Shows the gesture to the swipe. True means it has taken the event and nothing else should see it.
     *
     * [cancelOthers] is called once, when a drag is taken over, with the event to give the views underneath so that
     * a press they had begun is dropped.
     */
    fun onTouch(event: MotionEvent, cancelOthers: (MotionEvent) -> Unit): Boolean {
        // Until the tabs have come to rest they are not to be grabbed again; the touch goes nowhere.
        if (settling || previewing) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                watching = isInside(host, event.x, event.y)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!dragging) watching = false
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (dragging) {
                    moveTo(event.x)
                    return true
                }
                if (watching && shouldTakeOver(event)) {
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    cancelOthers(cancel)
                    cancel.recycle()
                    moveTo(event.x)
                    return true
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                velocity?.addMovement(event)
                val wasDragging = dragging
                if (wasDragging) release(cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL)
                watching = false
                velocity?.recycle()
                velocity = null
                return wasDragging
            }
        }
        return false
    }

    /** Decides, once the finger has travelled far enough to tell, whether this is a drag between tabs. */
    private fun shouldTakeOver(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) < touchSlop && abs(dy) < touchSlop) return false
        // Decided once: a gesture that started out as a scroll stays one however it wanders afterwards.
        watching = false
        if (abs(dx) < abs(dy) * SIDEWAYS_RATIO) return false

        // The finger moving towards the start of the screen pulls in the tab from the end, whichever way the
        // language reads; which tab that is depends on the reading direction.
        val towardsEnd = dx < 0
        val rightToLeft = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val wanted = if (towardsEnd != rightToLeft) 1 else -1
        val from = current() ?: return false
        val to = neighbour(wanted) ?: return false
        if (startsOnSomethingSideways(from, towardsEnd)) return false

        steps = wanted
        leaving = from
        arriving = to
        dragOriginX = event.x
        dragging = true
        to.visibility = View.VISIBLE
        return true
    }

    /**
     * Whether the drag began on something that wants sideways movement for itself.
     *
     * A text field, where it moves the cursor or selects, and anything that scrolls sideways and still has room to
     * in that direction: the folder path above the folders is one, and it gets its drag first.
     */
    private fun startsOnSomethingSideways(view: View, towardsEnd: Boolean): Boolean {
        if (!view.isShown || !isInside(view, downX, downY)) return false
        if (view is EditText || view.canScrollHorizontally(if (towardsEnd) 1 else -1)) return true
        return view is ViewGroup &&
            (0 until view.childCount).any { startsOnSomethingSideways(view.getChildAt(it), towardsEnd) }
    }

    private fun moveTo(x: Float) {
        val width = host.width.toFloat()
        val towardsEnd = arrivesFromEnd()
        val offset = (x - dragOriginX).coerceIn(if (towardsEnd) -width else 0f, if (towardsEnd) 0f else width)
        place(offset)
    }

    /** Puts the leaving tab [offset] off its place and the arriving one right beside it. */
    private fun place(offset: Float) {
        val width = host.width.toFloat()
        leaving?.translationX = offset
        arriving?.translationX = offset + if (arrivesFromEnd()) width else -width
        progress(steps, if (width > 0f) abs(offset) / width else 0f)
    }

    /** True when the arriving tab comes in from the right-hand side, which is a drag to the left. */
    private fun arrivesFromEnd(): Boolean = (steps > 0) != (host.layoutDirection == View.LAYOUT_DIRECTION_RTL)

    /**
     * The back gesture towards the tab [wanted] along, shown as the start of the same move a drag makes.
     *
     * False where there is nothing to show it with; the gesture then just does what it does when let go.
     */
    fun beginPreview(wanted: Int): Boolean {
        if (settling || dragging || previewing) return false
        val from = current() ?: return false
        val to = neighbour(wanted) ?: return false
        steps = wanted
        leaving = from
        arriving = to
        previewing = true
        to.visibility = View.VISIBLE
        return true
    }

    /** Moves the two tabs to where a back gesture [fraction] of the way across puts them. */
    fun preview(fraction: Float) {
        if (!previewing) return
        val reach = host.width * PREVIEW_FRACTION * fraction
        place(if (arrivesFromEnd()) -reach else reach)
    }

    /** Lets go of a back gesture: the move is finished when it was [committed], and undone when it was not. */
    fun endPreview(committed: Boolean) {
        if (!previewing) return
        previewing = false
        settleFrom(leaving ?: return, committed)
    }

    private fun release(cancelled: Boolean) {
        dragging = false
        val from = leaving ?: return
        val width = host.width.toFloat()
        val towardsEnd = arrivesFromEnd()
        val offset = from.translationX
        velocity?.computeCurrentVelocity(1_000)
        val speed = velocity?.xVelocity ?: 0f
        val flungOn = if (towardsEnd) speed < -flingVelocity else speed > flingVelocity
        val flungBack = if (towardsEnd) speed > flingVelocity else speed < -flingVelocity
        // Past the middle, or thrown that way; and never against a throw back the other way.
        val finish = !cancelled && !flungBack && (flungOn || abs(offset) > width * COMMIT_FRACTION)
        settleFrom(from, finish)
    }

    /** Runs the two tabs the rest of the way, or back to where they were. */
    private fun settleFrom(from: View, finish: Boolean) {
        val width = host.width.toFloat()
        val towardsEnd = arrivesFromEnd()
        val offset = from.translationX
        val target = if (!finish) 0f else if (towardsEnd) -width else width
        val remaining = abs(target - offset) / width.coerceAtLeast(1f)
        settling = true
        from
            .animate()
            .translationX(target)
            .setDuration((SETTLE_MILLIS * remaining).toLong())
            .setInterpolator(DecelerateInterpolator())
            .setUpdateListener { place(from.translationX) }
            .withEndAction { settle(finish) }
            .start()
    }

    private fun settle(finished: Boolean) {
        val from = leaving
        val to = arriving
        from?.animate()?.setUpdateListener(null)
        // The tab change first, while both views are still where the drag left them, so the frame in between shows
        // the arriving tab in place and not the leaving one snapped back over it.
        if (finished) {
            commit(steps)
        } else {
            to?.visibility = View.GONE
            progress(steps, 0f)
        }
        from?.translationX = 0f
        to?.translationX = 0f
        leaving = null
        arriving = null
        settling = false
    }

    private fun isInside(view: View, x: Float, y: Float): Boolean {
        val at = IntArray(2).also(view::getLocationInWindow)
        return x >= at[0] && x < at[0] + view.width && y >= at[1] && y < at[1] + view.height
    }

    private companion object {
        /** How many times further sideways than up or down the finger has to be going for it to count. */
        const val SIDEWAYS_RATIO = 1.5f

        /** How far across the next tab has to have come to stay when let go without a throw. */
        const val COMMIT_FRACTION = 0.4f

        /** A deliberate throw, a few times the speed that merely counts as a fling. */
        const val FLING_FACTOR = 6

        /** The time to settle across the whole width; a shorter way left takes proportionally less. */
        const val SETTLE_MILLIS = 250

        /** How far across a back gesture brings the next tab at most, before it is let go. */
        const val PREVIEW_FRACTION = 0.3f
    }
}
