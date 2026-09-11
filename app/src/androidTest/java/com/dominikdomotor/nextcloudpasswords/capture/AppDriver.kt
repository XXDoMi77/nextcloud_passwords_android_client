package com.dominikdomotor.nextcloudpasswords.capture

import android.app.Activity
import android.graphics.Rect
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.google.android.material.R as MaterialR
import com.google.android.material.textfield.TextInputLayout

/**
 * Drives one launched activity from a test, on the main thread, without Espresso.
 *
 * Espresso's actions inject touches through a hidden `InputManager` method that Android 17 removed, and its window
 * lookup stopped finding dialogs there too. So everything here works on the views themselves - click listeners,
 * scroll requests, the platform's own list of window roots - which holds on every version and never races a departing
 * sheet for a touch either. Shared by the cameras: the theme tour, which draws its own pictures, and the store set,
 * which has the host take them.
 *
 * Every wait polls a condition on the main thread rather than trusting an idle signal, because the app's lists load
 * and its sheets open on their own schedule, off the main thread or a frame later.
 */
class AppDriver(val scenario: ActivityScenario<out Activity>) {
    /** The activity's window decor, held so a dialog can be told apart from it and so it can be drawn. */
    val decor: View

    init {
        lateinit var found: View
        scenario.onActivity { found = it.window.decorView }
        decor = found
    }

    /** Runs [action] on the view with [id], on the main thread. */
    fun act(id: Int, action: (View) -> Unit) =
        scenario.onActivity { activity ->
            action(checkNotNull(activity.findViewById(id)) { "no view ${activity.resources.getResourceEntryName(id)}" })
        }

    /** Fires the view's click listener: the screen a touch would open, without the touch. */
    fun click(id: Int) = act(id) { it.performClick() }

    fun shown(id: Int): Boolean {
        var shown = false
        scenario.onActivity { shown = it.findViewById<View>(id)?.isShown == true }
        return shown
    }

    fun waitForView(id: Int) {
        require(waitUntil { shown(id) }) { "${name(id)} never appeared" }
    }

    /**
     * Waits until the password list is on screen with rows in it, or the app has gone to the sign-in screen.
     *
     * Rows on screen, not items in the adapter: during a first sync the list is hidden behind a progress bar while
     * the adapter already holds what has arrived. The wait is generous for the same reason - a first sync fetches
     * everything - and a signed-out app is recognised at once, because it finishes this activity on its way out.
     */
    fun waitForRows(): Boolean {
        val deadline = System.currentTimeMillis() + FIRST_SYNC_MILLIS
        while (System.currentTimeMillis() < deadline) {
            if (scenario.state == Lifecycle.State.DESTROYED) return false
            var shown = false
            runCatching {
                scenario.onActivity {
                    val list = it.findViewById<RecyclerView>(R.id.recyclerview_passwords)
                    shown = list != null && list.isShown && list.childCount > 0
                }
            }
            if (shown) return true
            Thread.sleep(POLL_MILLIS)
        }
        Log.w(TAG, "The password list stayed empty for ${FIRST_SYNC_MILLIS / 1000}s")
        return false
    }

    /**
     * Taps a tab and waits for the switch to finish, not merely to start.
     *
     * The tabs are kept alive and shown or hidden with an animation, and the incoming tab's views are "shown" from the
     * first frame of it - a picture taken then has both tabs on it, one sliding over the other. The outgoing tab's
     * view only stops being shown when its animation ends, so that is what is waited for: exactly one tab on screen.
     */
    fun switchTab(navigationId: Int, markerId: Int) {
        click(navigationId)
        require(
            waitUntil {
                var settled = false
                scenario.onActivity { activity ->
                    val tabs = (activity as FragmentActivity).supportFragmentManager.fragments
                    settled =
                        activity.findViewById<View>(markerId)?.isShown == true &&
                            tabs.count { it.view?.isShown == true } == 1
                }
                settled
            }
        ) {
            "the ${name(navigationId)} tab never settled"
        }
    }

    /** Clicks the first row of the list with [id], through the view its listener is on, if any. */
    fun clickFirstRow(id: Int) = act(id) { list ->
        val row = checkNotNull((list as RecyclerView).findViewHolderForAdapterPosition(0)) { "no rows" }.itemView
        clickable(row).performClick()
    }

    /**
     * Clicks the view showing [text], or the nearest clickable view around it.
     *
     * A row's listener may sit on the row itself or on a card inside it, and a label never has one of its own, so the
     * search walks outwards from the text until something answers to a click.
     */
    fun clickText(text: String) = onMain {
        clickable(checkNotNull(findText(topRoot(), text)) { "no view reads '$text'" }).performClick()
    }

    /** Whether some view on the top window currently reads [text]. */
    fun shownText(text: String): Boolean {
        var shown = false
        onMain { shown = findText(topRoot(), text) != null }
        return shown
    }

    /** Whether some view inside the view with [containerId] currently reads [text]. */
    fun shownTextIn(containerId: Int, text: String): Boolean {
        var shown = false
        scenario.onActivity { shown = it.findViewById<View>(containerId)?.let { c -> findText(c, text) } != null }
        return shown
    }

    /** The app's own wording for [id], so a camera finds views by the same strings the user reads. */
    fun string(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    /** How many rows the list with [id] currently holds. */
    fun rowCount(id: Int): Int {
        var count = 0
        act(id) { count = (it as RecyclerView).adapter?.itemCount ?: 0 }
        return count
    }

    /** The text field with [id]. */
    fun fieldOf(id: Int): EditText {
        lateinit var field: EditText
        act(id) { field = it as EditText }
        return field
    }

    /** Clicks the view described as [description] for accessibility - an icon button, an action menu item. */
    fun clickDescription(description: String) = onMain {
        val found = ArrayList<View>()
        topRoot().findViewsWithText(found, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        checkNotNull(found.firstOrNull { it.isShown }) { "nothing is described as '$description'" }.performClick()
    }

    /** The Material text box labelled [hint], on whichever window is on top. */
    fun layoutWithHint(hint: String): TextInputLayout {
        lateinit var layout: TextInputLayout
        onMain { layout = checkNotNull(findLayoutWithHint(topRoot(), hint)) { "no text box is labelled '$hint'" } }
        return layout
    }

    /** The text field inside the box labelled [hint]. */
    fun fieldWithHint(hint: String): EditText =
        checkNotNull(layoutWithHint(hint).editText) { "the '$hint' box has no field" }

    /** Presses the eye on a password box, so the picture shows the password rather than dots. */
    fun revealPassword(hint: String) {
        val layout = layoutWithHint(hint)
        onMain { layout.findViewById<View>(MaterialR.id.text_input_end_icon).performClick() }
    }

    /** Puts [text] into a field the way a paste would, in one go rather than a keystroke at a time. */
    fun type(field: EditText, text: String) = onMain {
        field.requestFocus()
        field.setText(text)
        field.setSelection(text.length)
    }

    /**
     * Raises the keyboard on [field] and waits until it is really up.
     *
     * The keyboard is its own window, so nothing in the view tree says whether it is showing; the window insets do.
     */
    fun showKeyboard(field: EditText) {
        onMain {
            field.requestFocus()
            ViewCompat.getWindowInsetsController(field)?.show(WindowInsetsCompat.Type.ime())
        }
        if (!waitUntil { ViewCompat.getRootWindowInsets(field)?.isVisible(WindowInsetsCompat.Type.ime()) == true }) {
            Log.w(TAG, "no keyboard came up; the emulator may have a hardware keyboard attached")
        }
    }

    /**
     * Scrolls so that the view reading [text] sits at the very top of its scrolling parent.
     *
     * Exact, where a drag never is: the offset is measured in the scroller's own coordinates and applied as one
     * scroll, so a heading lands on the first line whatever was added above it since the last release.
     */
    fun scrollTextToTop(text: String) = onMain {
        val view = checkNotNull(findText(decor, text)) { "no view reads '$text'" }
        val parent = checkNotNull(scrollParentOf(view)) { "'$text' is not inside a scrolling view" }
        val bounds = Rect(0, 0, view.width, view.height)
        parent.offsetDescendantRectToMyCoords(view, bounds)
        parent.scrollTo(0, bounds.top + parent.scrollY)
    }

    /** Brings the view with [id] into its scroll parent's viewport, the way a scroll-to action would. */
    fun scrollIntoView(id: Int) = act(id) { it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true) }

    /**
     * The root view of a dialog or sheet window, if one is up over the activity.
     *
     * The platform's own list of the process's window roots, which is public API and needs no reflection into
     * `WindowManagerGlobal`. Main thread only, like everything else that touches views.
     */
    fun dialogRoot(): View? =
        WindowInspector.getGlobalWindowViews().lastOrNull { it !== decor && it.isAttachedToWindow && it.isShown }

    fun waitForDialog() {
        require(waitUntil { dialogRoot() != null }) { "no dialog appeared" }
    }

    /**
     * Backs out of the dialog or sheet and waits until it is gone and the activity has the window again.
     *
     * The wait is the point. A sheet slides away over a few frames, and a tap sent straight after the back press
     * would land in the departing sheet, not on the tab bar.
     */
    fun closeDialog() {
        pressBack()
        require(waitUntil { dialogRoot() == null && decor.hasWindowFocus() }) { "the dialog did not close" }
    }

    /**
     * The back key, sent through the instrumentation.
     *
     * The instrumentation has always been able to send a key to the app it is instrumenting, and this is the only
     * injection the cameras need.
     */
    fun pressBack() = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

    /**
     * Polls a condition evaluated on the main thread.
     *
     * Lists load and dialogs open on their own schedule - off the main thread, or a frame later - and there is no
     * one signal to wait on, so the driver asks again every few frames until the screen agrees or time runs out.
     */
    fun waitUntil(timeoutMillis: Long = WAIT_MILLIS, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            var met = false
            runCatching { onMain { met = condition() } }
            if (met) return true
            Thread.sleep(POLL_MILLIS)
        }
        return false
    }

    /** The window a tap would reach: the dialog if one is up, the activity otherwise. */
    private fun topRoot(): View = dialogRoot() ?: decor

    private fun name(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.resources.getResourceEntryName(id)

    private fun clickable(view: View): View {
        var candidate: View? = view
        while (candidate != null && !candidate.isClickable) candidate = candidate.parent as? View
        return candidate ?: view
    }

    private fun findText(root: View, text: String): View? {
        val found = ArrayList<View>()
        root.findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT)
        return found.firstOrNull { it.isShown }
    }

    private fun findLayoutWithHint(root: View, hint: String): TextInputLayout? {
        if (root is TextInputLayout && root.hint == hint) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findLayoutWithHint(root.getChildAt(i), hint)?.let { return it }
        return null
    }

    private fun scrollParentOf(view: View): ViewGroup? {
        var candidate = view.parent as? ViewGroup
        while (candidate != null && !candidate.isScrollContainer && !candidate.canScrollVertically(1) && !candidate.canScrollVertically(-1)) {
            candidate = candidate.parent as? ViewGroup
        }
        return candidate
    }

    companion object {
        const val TAG = "AppDriver"
        const val WAIT_MILLIS = 15_000L

        /** Long enough for a first sync after signing in, which fetches every password and folder. */
        const val FIRST_SYNC_MILLIS = 90_000L
        const val POLL_MILLIS = 200L

        fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }
}
