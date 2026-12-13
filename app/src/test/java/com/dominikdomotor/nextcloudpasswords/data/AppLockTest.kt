package com.dominikdomotor.nextcloudpasswords.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    @Test
    fun theFirstWrongAttemptsCostNothing() {
        for (failures in 1 until AppLock.FREE_ATTEMPTS) assertEquals(0L, AppLock.waitAfter(failures))
    }

    @Test
    fun theWaitDoublesAndThenStopsGrowing() {
        val first = AppLock.waitAfter(AppLock.FREE_ATTEMPTS)
        assertEquals(30_000L, first)
        assertEquals(first * 2, AppLock.waitAfter(AppLock.FREE_ATTEMPTS + 1))
        assertEquals(first * 4, AppLock.waitAfter(AppLock.FREE_ATTEMPTS + 2))
        assertEquals(600_000L, AppLock.waitAfter(AppLock.FREE_ATTEMPTS + 8))
        // Far past the cap, where a shift without a limit would wrap around to nothing.
        assertEquals(600_000L, AppLock.waitAfter(10_000))
    }

    @Test
    fun theSameSecretAndSaltGiveTheSameHash() {
        val salt = ByteArray(16) { it.toByte() }
        assertArrayEquals(AppLock.hash("2580", salt), AppLock.hash("2580", salt))
        assertEquals(32, AppLock.hash("2580", salt).size)
    }

    @Test
    fun anotherSecretOrAnotherSaltGivesAnotherHash() {
        val salt = ByteArray(16) { it.toByte() }
        val other = ByteArray(16) { (it + 1).toByte() }
        assertFalse(AppLock.hash("2580", salt).contentEquals(AppLock.hash("2581", salt)))
        assertFalse(AppLock.hash("2580", salt).contentEquals(AppLock.hash("2580", other)))
        assertTrue(AppLock.MIN_LENGTH >= 4)
    }
}
