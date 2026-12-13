package com.dominikdomotor.nextcloudpasswords.features.navigation

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Dragging sideways between the three tabs.
 *
 * The touches are handed to the activity the way the system hands them over, one event at a time with times of their
 * own, so the app's own handling decides what they mean: how far is far enough, what counts as a throw, and which
 * drags are not for the tabs at all.
 */
@RunWith(AndroidJUnit4::class)
class SwipeBetweenTabsTest {
    @Test
    fun aSidewaysDragMovesToTheNextTab() =
        FeatureRun.on("swipe-between-tabs") {
            val width = app.decor.width.toFloat()
            val middle = app.decor.height / 2f

            step("Half way through a drag both tabs are on screen") {
                assertEquals(R.id.navigation_passwords, selectedTab())
                val gesture = Gesture(app, width * 0.9f, middle)
                gesture.moveTo(width * 0.5f, middle, steps = 8, millis = 400)
                assertTrue("The next tab did not come in beside this one.", app.waitUntil { app.shown(R.id.settingsList) })
                var left = 0f
                app.act(R.id.settingsList) { left = IntArray(2).also(it::getLocationInWindow)[0].toFloat() }
                assertTrue("The next tab is not following the finger (its edge is at $left of $width).", left > width * 0.3f && left < width * 0.9f)
                assertEquals("The tab changed before the finger was lifted.", R.id.navigation_passwords, selectedTab())
                gesture.moveTo(width * 0.85f, middle, steps = 8, millis = 400)
                gesture.up()
                assertTrue("A drag taken back did not leave the tab as it was.", app.waitUntil { !app.shown(R.id.settingsList) })
                assertEquals(R.id.navigation_passwords, selectedTab())
            }

            step("A drag past the middle goes to Settings") {
                drag(from = 0.9f, to = 0.2f, millis = 500)
                assertTrue("The tab did not change.", app.waitUntil { selectedTab() == R.id.navigation_settings })
                assertTrue("Settings is selected and not showing.", app.waitUntil { app.shown(R.id.settingsList) && restsInPlace(R.id.settingsList) })
            }

            step("There is no tab beyond the last one") {
                drag(from = 0.9f, to = 0.2f, millis = 500)
                Thread.sleep(SETTLE_MILLIS)
                assertEquals(R.id.navigation_settings, selectedTab())
                assertTrue("The last tab was dragged out of place.", restsInPlace(R.id.settingsList))
            }

            step("A short quick throw is enough") {
                drag(from = 0.3f, to = 0.5f, millis = 60)
                assertTrue("A throw did not go back to Passwords.", app.waitUntil { selectedTab() == R.id.navigation_passwords })
            }

            step("A short slow drag falls back") {
                drag(from = 0.3f, to = 0.5f, millis = 900)
                Thread.sleep(SETTLE_MILLIS)
                assertEquals(R.id.navigation_passwords, selectedTab())
            }

            step("Scrolling up and down does not change the tab") {
                val gesture = Gesture(app, width * 0.5f, middle * 1.4f)
                gesture.moveTo(width * 0.6f, middle * 0.6f, steps = 8, millis = 200)
                gesture.up()
                Thread.sleep(SETTLE_MILLIS)
                assertEquals(R.id.navigation_passwords, selectedTab())
            }

            step("A drag along the tab bar does not change the tab") {
                var barMiddle = 0f
                app.act(R.id.nav_view) { barMiddle = IntArray(2).also(it::getLocationInWindow)[1] + it.height / 2f }
                val gesture = Gesture(app, width * 0.9f, barMiddle)
                gesture.moveTo(width * 0.2f, barMiddle, steps = 8, millis = 300)
                gesture.cancel()
                Thread.sleep(SETTLE_MILLIS)
                assertEquals(R.id.navigation_passwords, selectedTab())
            }

            step("Dragging the other way goes to Folders, and the bar still works afterwards") {
                drag(from = 0.2f, to = 0.9f, millis = 500)
                assertTrue("The tab did not change.", app.waitUntil { selectedTab() == R.id.navigation_folders })
                app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                assertEquals(R.id.navigation_passwords, selectedTab())
            }
        }

    /** A drag across the middle of the screen, from and to fractions of its width, lifted at the end. */
    private fun FeatureRun.drag(from: Float, to: Float, millis: Long) {
        val width = app.decor.width.toFloat()
        val y = app.decor.height / 2f
        Gesture(app, width * from, y).apply {
            moveTo(width * to, y, steps = 10, millis = millis)
            up()
        }
    }

    private fun FeatureRun.selectedTab(): Int {
        var selected = 0
        app.act(R.id.nav_view) { selected = (it as BottomNavigationView).selectedItemId }
        return selected
    }

    /** Whether the tab holding [id] has stopped moving and sits where a tab belongs. */
    private fun FeatureRun.restsInPlace(id: Int): Boolean {
        var translation = 1f
        app.act(id) {
            var view: View = it
            var total = 0f
            while (view.id != R.id.nav_host_fragment_activity_overview) {
                total += view.translationX
                view = view.parent as? View ?: break
            }
            translation = total
        }
        return translation == 0f
    }

    /**
     * One finger on the screen: put down where it is made, then moved, then lifted or cancelled.
     *
     * The events carry times that advance by what the movement is said to take, which is what the speed of a throw is
     * worked out from, so a fast drag does not need the test to actually hurry.
     */
    private class Gesture(private val app: AppDriver, private var x: Float, private var y: Float) {
        private val downTime = SystemClock.uptimeMillis()
        private var time = downTime

        init {
            send(MotionEvent.ACTION_DOWN)
        }

        fun moveTo(toX: Float, toY: Float, steps: Int, millis: Long) {
            val fromX = x
            val fromY = y
            for (step in 1..steps) {
                x = fromX + (toX - fromX) * step / steps
                y = fromY + (toY - fromY) * step / steps
                time += millis / steps
                send(MotionEvent.ACTION_MOVE)
            }
        }

        fun up() = send(MotionEvent.ACTION_UP)

        fun cancel() = send(MotionEvent.ACTION_CANCEL)

        private fun send(action: Int) {
            val event = MotionEvent.obtain(downTime, time, action, x, y, 0)
            app.scenario.onActivity { it.dispatchTouchEvent(event) }
            event.recycle()
        }
    }

    private companion object {
        /** Longer than the tabs take to come to rest after a release. */
        const val SETTLE_MILLIS = 600L
    }
}
