package com.dominikdomotor.nextcloudpasswords.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clock is a plain number here, so a fifteen-second window is fifteen assertions rather than fifteen seconds of
 * waiting. Times are round numbers from an arbitrary origin; only the differences matter.
 */
class FaviconThrottlePolicyTest {
    private val policy = FaviconThrottlePolicy()

    @Test
    fun `nothing waits while the server has not pushed back`() {
        policy.beginRun()
        repeat(20) { policy.onAccepted(START + it * 100L) }

        assertEquals(0L, policy.waitMillisBefore(START + 2_000))
        assertEquals(8, policy.maxInFlight(8))
        assertFalse(policy.isExhausted())
    }

    @Test
    fun `the extra workers stand down after the first rejection`() {
        policy.beginRun()
        assertEquals(8, policy.maxInFlight(8))

        policy.onRateLimited(START)

        assertEquals(2, policy.maxInFlight(8))
    }

    @Test
    fun `a caller asking for fewer than the throttled width still gets what it asked for`() {
        policy.beginRun()
        policy.onRateLimited(START)

        assertEquals(1, policy.maxInFlight(1))
    }

    @Test
    fun `Retry-After decides the pause when the server sends one`() {
        policy.beginRun()
        policy.onRateLimited(START, retryAfterMillis = 7_000)

        assertEquals(7_000L, policy.waitMillisBefore(START))
        assertEquals(0L, policy.waitMillisBefore(START + 7_000))
    }

    @Test
    fun `Retry-After is capped so a bad value cannot park the sync`() {
        policy.beginRun()
        policy.onRateLimited(START, retryAfterMillis = 3_600_000)

        assertEquals(60_000L, policy.waitMillisBefore(START))
    }

    @Test
    fun `without Retry-After the pause runs until the oldest counted request ages out`() {
        policy.beginRun()
        // Five went through over two seconds, then the sixth was refused.
        repeat(5) { policy.onAccepted(START + it * 500L) }
        policy.onRateLimited(START + 2_000)

        // The oldest was at START, so the slot frees one default window after it, not one window from now.
        assertEquals(13_000L, policy.waitMillisBefore(START + 2_000))
        assertEquals(0L, policy.waitMillisBefore(START + 15_000))
    }

    @Test
    fun `a retry never fires inside the window it was rejected in`() {
        policy.beginRun()
        policy.onAccepted(START)
        policy.onRateLimited(START + 1_000)

        // The old back-off retried at 2, 4 and 8 seconds - all of them inside a fifteen-second window, which is how a
        // password used to burn its whole attempt budget without a single request being let through.
        listOf(2_000L, 4_000L, 8_000L).forEach { retryAt ->
            assertTrue("a retry at ${retryAt}ms would land inside the window", policy.waitMillisBefore(START + retryAt) > 0)
        }
    }

    @Test
    fun `the window estimate grows when the first request after a pause is refused again`() {
        policy.beginRun()
        assertEquals(15_000L, policy.windowEstimateMillis())

        policy.onRateLimited(START)
        // The pause ends at START + 15_000 and the very next answer is another rejection: too short.
        policy.onRateLimited(START + 15_000)

        assertEquals(20_000L, policy.windowEstimateMillis())
    }

    @Test
    fun `the estimate sticks once a request gets through after a pause`() {
        policy.beginRun()
        policy.onRateLimited(START)
        policy.onRateLimited(START + 15_000)
        assertEquals(20_000L, policy.windowEstimateMillis())

        // A request lands after the second pause, so the estimate that produced it was wide enough.
        policy.onAccepted(START + 35_000)
        // A later rejection is the next window filling up normally, not evidence the estimate is wrong.
        policy.onRateLimited(START + 40_000)

        assertEquals(20_000L, policy.windowEstimateMillis())
    }

    @Test
    fun `the estimate stops growing at a minute`() {
        policy.beginRun()
        var now = START
        repeat(20) {
            policy.onRateLimited(now)
            now += policy.waitMillisBefore(now)
        }

        assertEquals(60_000L, policy.windowEstimateMillis())
    }

    @Test
    fun `a rejection never exhausts the run on its own`() {
        policy.beginRun()
        var now = START
        // Refused, then let through, over and over: slow, but always making progress.
        repeat(20) {
            policy.onRateLimited(now)
            now += policy.waitMillisBefore(now)
            policy.onAccepted(now)
            assertFalse(policy.isExhausted())
        }
    }

    @Test
    fun `the run gives up once nothing at all gets through`() {
        policy.beginRun()
        var now = START
        repeat(5) {
            policy.onRateLimited(now)
            now += policy.waitMillisBefore(now)
        }

        // Otherwise this is an unbounded retry loop, in a scope that lives as long as the process.
        assertTrue(policy.isExhausted())
    }

    @Test
    fun `rejections while everyone is already paused do not count towards giving up`() {
        policy.beginRun()
        // Eight workers in flight all come back refused at nearly the same moment. That is one pause, not eight.
        repeat(8) { policy.onRateLimited(START + it) }

        assertFalse(policy.isExhausted())
    }

    @Test
    fun `a new run forgets the rejections but keeps what it learned`() {
        policy.beginRun()
        policy.onRateLimited(START)
        policy.onRateLimited(START + 15_000)
        assertEquals(20_000L, policy.windowEstimateMillis())
        assertEquals(2, policy.maxInFlight(8))

        policy.beginRun()

        // Full width again, so a server whose admin has since loosened the limit is not held back by the old one.
        assertEquals(8, policy.maxInFlight(8))
        assertEquals(0L, policy.waitMillisBefore(START + 20_000))
        assertFalse(policy.isExhausted())
        // The window is the one thing worth remembering: it is a property of the server, not of this run.
        assertEquals(20_000L, policy.windowEstimateMillis())
    }

    private companion object {
        const val START = 1_000_000L
    }
}
