package com.dominikdomotor.nextcloudpasswords.data

import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.min

/**
 * Decides when a favicon request may be sent, from what the server has actually said.
 *
 * The favicon endpoint allows a number of requests in any window of a few seconds, and both numbers are the admin's to
 * configure - the client cannot ask what they are. So this learns the window instead of assuming one, from the only
 * two facts a client gets: when a request was counted, and when one was rejected.
 *
 * All state is decided from a caller-supplied `now`, so the whole thing is testable without a clock or a network. It
 * is shared by every worker and touched from all of them, hence the locking; nothing here blocks, so the lock is only
 * ever held for a few field reads.
 *
 * What it deliberately does not do is pace requests at an estimated rate. A rejected request costs nothing on this
 * server - it is answered immediately and is not counted against the window - so pacing would buy a little less radio
 * traffic in exchange for a second estimate that is biased high, because a server under concurrency admits slightly
 * more than its own limit. Standing the extra workers down on the first rejection gets most of that benefit for none
 * of the guesswork.
 */
@Singleton
class FaviconThrottlePolicy @Inject constructor() {
    /** How wide the server's window looks so far. Learned once and kept for the life of the process. */
    private var windowMillis = DEFAULT_WINDOW_MILLIS

    /** When each request the server is still counting was answered, oldest first. */
    private val counted = ArrayDeque<Long>()

    private var pausedUntilMillis = 0L

    /** True while the next answer we get is the verdict on whether the last pause was long enough. */
    private var awaitingProbeResult = false

    private var everRejected = false
    private var consecutivePauses = 0

    /**
     * Starts a fresh run, keeping only what was learned about the window.
     *
     * The rejection history is deliberately *not* kept: a run that begins at full concurrency and immediately collects
     * a few rejections is how the client notices that the admin has since loosened or switched off the limit. Those
     * rejections are free, and the alternative is a client that stays slow until the process is restarted.
     */
    @Synchronized
    fun beginRun() {
        counted.clear()
        pausedUntilMillis = 0L
        awaitingProbeResult = false
        everRejected = false
        consecutivePauses = 0
    }

    /** How long the caller must wait before sending. Zero means send now. */
    @Synchronized fun waitMillisBefore(now: Long): Long = (pausedUntilMillis - now).coerceAtLeast(0)

    /**
     * Requests allowed in flight at once, never more than [ceiling].
     *
     * Full width until the server rejects something, so a server with throttling switched off is never slowed down by
     * a limit it does not have.
     */
    @Synchronized
    fun maxInFlight(ceiling: Int): Int = if (everRejected) min(THROTTLED_IN_FLIGHT, ceiling) else ceiling

    /**
     * Records a request the server answered, whatever the answer was.
     *
     * A 404 counts exactly like an icon: the window is about requests the server accepted, and it has no opinion on
     * whether one of them had an image at the end of it.
     */
    @Synchronized
    fun onAccepted(now: Long) {
        counted.addLast(now)
        dropAgedOut(now)
        awaitingProbeResult = false
        consecutivePauses = 0
    }

    /**
     * Records a rejection and holds every worker back until the window should have room again.
     *
     * The estimate grows only when a pause ends and the very next answer is another rejection, because that is the one
     * case that means the pause was too short. A rejection *after* something succeeded is just the next window filling
     * up normally, which is expected and says nothing about the width.
     *
     * With more than one request in flight this can still misread a rejection that raced ahead of a success from the
     * same moment. It costs one growth step of an estimate that is capped anyway, and the extra workers have already
     * stood down by then, so it is not worth the round of synchronisation it would take to be sure.
     */
    @Synchronized
    fun onRateLimited(now: Long, retryAfterMillis: Long? = null) {
        everRejected = true
        if (now >= pausedUntilMillis) {
            if (awaitingProbeResult) windowMillis = min(windowMillis + WINDOW_GROWTH_MILLIS, MAX_WINDOW_MILLIS)
            consecutivePauses++
            awaitingProbeResult = true
        }
        pausedUntilMillis = maxOf(pausedUntilMillis, resumeAt(now, retryAfterMillis))
    }

    /**
     * Whether to stop trying for this run.
     *
     * Rejections cost a password no attempts, which is what stops one from being abandoned mid-sync - but on its own
     * that is an unbounded retry loop, and the scope this runs in lives as long as the process. So a run that has been
     * turned away [MAX_CONSECUTIVE_PAUSES] times without getting a single request through gives up and leaves the rest
     * for the next sync. Any answer at all resets the count, so a slow account that is still making progress is never
     * cut off.
     */
    @Synchronized fun isExhausted(): Boolean = consecutivePauses >= MAX_CONSECUTIVE_PAUSES

    /** The learned window width, for logging and tests. */
    @Synchronized fun windowEstimateMillis(): Long = windowMillis

    /**
     * When the window should have room again.
     *
     * `Retry-After` wins when the server sends one, capped so a bad value cannot park the sync for an hour. Otherwise
     * the answer is the oldest request the server is still counting, plus the window: that is the moment it ages out
     * and frees the slot. With nothing counted - the very first request was already rejected - a whole window is the
     * only safe guess.
     */
    private fun resumeAt(now: Long, retryAfterMillis: Long?): Long {
        if (retryAfterMillis != null) return now + min(retryAfterMillis, MAX_RETRY_AFTER_MILLIS)
        dropAgedOut(now)
        return (counted.firstOrNull() ?: now) + windowMillis
    }

    private fun dropAgedOut(now: Long) {
        val cutoff = now - windowMillis
        while (counted.isNotEmpty() && counted.first() <= cutoff) counted.removeFirst()
    }

    private companion object {
        /** The Nextcloud Passwords default at the time of writing. A wrong guess is corrected by the first pause. */
        const val DEFAULT_WINDOW_MILLIS = 15_000L
        const val WINDOW_GROWTH_MILLIS = 5_000L
        const val MAX_WINDOW_MILLIS = 60_000L
        const val MAX_RETRY_AFTER_MILLIS = 60_000L

        /** Requests in flight once the server has pushed back. Enough to keep the connection busy, few enough to fit. */
        const val THROTTLED_IN_FLIGHT = 2

        const val MAX_CONSECUTIVE_PAUSES = 5
    }
}
