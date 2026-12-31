package com.dominikdomotor.nextcloudpasswords.ui

import androidx.core.graphics.ColorUtils
import android.view.animation.LinearInterpolator
import android.view.accessibility.AccessibilityManager
import android.view.Gravity
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ClipDrawable
import android.animation.ObjectAnimator
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.updatePadding
import com.dominikdomotor.nextcloudpasswords.R
import com.google.android.material.button.MaterialButton

/**
 * Every dialog in the app: a title, a body, and a row of buttons.
 *
 * Written rather than using `AlertDialog` for two reasons. Its button bar is a fixed arrangement of
 * `button1`/`button2`/`button3` around a weighted spacer, so a dialog that sets no neutral button still carries a
 * phantom one and the leading gap it creates. And it sizes title, content and buttons together, so forcing a common
 * height pushed the buttons off the bottom edge. Here the button row is a sibling of the content with its own height:
 * nothing is clipped, nothing is left over, and which button is destructive is the caller's choice rather than a
 * consequence of which slot it landed in.
 */
class AppDialog(private val activity: Activity) {
    private val dialog = ComponentDialog(activity, R.style.AlertDialogStyle)
    private val inflater = LayoutInflater.from(dialog.context)
    private val root = inflater.inflate(R.layout.app_dialog, null) as LinearLayout

    private val header: LinearLayout = root.findViewById(R.id.app_dialog_header)
    private val titleView: TextView = root.findViewById(R.id.app_dialog_title)
    private val contentHost: ViewGroup = root.findViewById(R.id.app_dialog_content)
    private val buttonRow: LinearLayout = root.findViewById(R.id.app_dialog_buttons)

    /** Kept so [show] can close the gap under a title; see [R.dimen.spacing_dialog_body_under_title]. */
    private var messageView: TextView? = null

    /** Inflate content with this so it picks up the dialog's own colours rather than the activity's. */
    val context = dialog.context

    fun title(@StringRes label: Int) = apply {
        titleView.setText(label)
        titleView.visibility = View.VISIBLE
        header.visibility = View.VISIBLE
    }

    fun message(text: CharSequence) = apply {
        val view = inflater.inflate(R.layout.app_dialog_message, contentHost, false) as TextView
        view.text = text
        messageView = view
        scrollingContent(view)
    }

    fun message(@StringRes text: Int) = message(activity.getString(text))

    fun content(view: View) = apply {
        contentHost.removeAllViews()
        contentHost.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /**
     * Content that is as tall as it is, and scrolls where the dialog is shorter than that.
     *
     * For a form or a list of choices. On a small screen, with a large font or with the keyboard up, the dialog has
     * less height than its content, and what does not fit would otherwise be cut off with no way to reach it. Content
     * that scrolls by itself, a list or an editor that fills the dialog, goes through [content] instead.
     */
    fun scrollingContent(view: View) = apply {
        contentHost.removeAllViews()
        contentHost.addView(
            ScrollView(context).apply {
                isFillViewport = true
                // The scrollbar goes in the dialog's own side margin: over the content it sat on top of a field's
                // border and the last letters of a line.
                val gutter = resources.getDimensionPixelSize(R.dimen.dialog_scrollbar_gutter)
                scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
                updatePadding(right = gutter)
                layoutParams =
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        .apply { rightMargin = -gutter }
                addView(
                    view,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
        )
    }

    /**
     * Adds a button to the right of the previous one, so callers add the dismissing action first.
     *
     * [destructive] marks the button that throws work away, whichever side it is on. In a confirmation that is the
     * "Yes" that discards a half-written password; in an editor it is the cancel.
     *
     * [dismissOnClick] is for buttons that validate before closing — a folder name that is still empty has to keep the
     * dialog open and show the error instead.
     */
    fun button(
        @StringRes label: Int,
        destructive: Boolean = false,
        dismissOnClick: Boolean = true,
        onClick: () -> Unit = {},
    ) = apply {
        val layout = if (destructive) R.layout.app_dialog_button_destructive else R.layout.app_dialog_button
        val button = inflater.inflate(layout, buttonRow, false) as MaterialButton
        button.setText(label)
        button.setOnClickListener {
            onClick()
            if (dismissOnClick) dialog.dismiss()
        }
        buttonRow.addView(button)
    }

    /**
     * Adds a button that closes the dialog, and that the dialog presses by itself after [afterMillis].
     *
     * For a dialog that only says something and asks nothing. The button fills from its leading edge while the
     * time runs, which says both that the dialog will go and that it can be sent away sooner. Somebody who has
     * asked the system for more time gets it, and with a screen reader, which has to read the dialog out first,
     * nothing closes by itself at all.
     */
    fun closingButton(@StringRes label: Int, afterMillis: Int) = apply {
        button(label)
        val button = buttonRow.getChildAt(buttonRow.childCount - 1) as MaterialButton
        val accessibility = activity.getSystemService(AccessibilityManager::class.java)
        if (accessibility.isTouchExplorationEnabled) return@apply
        val time =
            accessibility
                .getRecommendedTimeoutMillis(
                    afterMillis,
                    AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
                )
                .toLong()
        val fill =
            ClipDrawable(
                GradientDrawable().apply {
                    cornerRadius = button.resources.displayMetrics.heightPixels.toFloat()
                    setColor(ColorUtils.setAlphaComponent(button.currentTextColor, COUNTDOWN_FILL_ALPHA))
                },
                Gravity.START,
                ClipDrawable.HORIZONTAL,
            )
        // Inset like the button's own shape, which is drawn short of the view's top and bottom.
        button.foreground = InsetDrawable(fill, 0, button.insetTop, 0, button.insetBottom)
        dialog.setOnShowListener {
            ObjectAnimator.ofInt(fill, "level", 0, CLIP_LEVEL_FULL).apply {
                duration = time
                interpolator = LinearInterpolator()
                start()
            }
            // Not at the animation's end: with animations switched off that end is at once.
            button.postDelayed({ dismiss() }, time)
        }
    }

    /**
     * Adds the reset button, beside the title and as an icon rather than a word.
     *
     * Not in the button row because it is not one of the row's answers - it changes the dialog's contents and leaves
     * it open, so it never dismisses. It used to sit at the start of that row, and on a narrow screen that was one
     * button too many: the row stacked, the icon took a line to itself, and the last control of the colour picker
     * was pushed out of sight. Up here it costs no height at all, and it is well away from the button a hurried tap
     * is aiming for.
     */
    fun resetButton(onClick: () -> Unit) = apply {
        val button = inflater.inflate(R.layout.app_dialog_button_reset, header, false) as MaterialButton
        button.setOnClickListener { onClick() }
        header.addView(button)
        header.visibility = View.VISIBLE
    }

    fun dismiss() = dialog.dismissIfAttached()

    /** False once dismissed, so a late callback knows not to touch views that are gone. */
    val isShowing: Boolean
        get() = dialog.isShowing

    fun onDismiss(action: () -> Unit) = apply { dialog.setOnDismissListener { action() } }

    /**
     * Intercepts back inside the dialog.
     *
     * Return true when the press was used for something — the folder picker walks up a level — and false to let the
     * dialog close as usual.
     */
    fun onBack(handler: () -> Boolean) = apply { backHandler = handler }

    private var backHandler: () -> Boolean = { false }

    /**
     * Back closes the dialog, unless [onBack] has a use for it, and the gesture shows that before it is let go:
     * the dialog draws back a little, as the platform's own do.
     */
    private fun previewBack() {
        dialog.onBackPressedDispatcher.addCallback(
            object : OnBackPressedCallback(true) {
                override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                    root.animate().cancel()
                    val scale = 1f - DIALOG_BACK_SCALE * backEvent.progress
                    root.scaleX = scale
                    root.scaleY = scale
                }

                override fun handleOnBackCancelled() = settle()

                override fun handleOnBackPressed() {
                    if (backHandler()) settle() else dialog.cancel()
                }

                private fun settle() {
                    root.animate().scaleX(1f).scaleY(1f).setDuration(SETTLE_MILLIS).start()
                }
            }
        )
    }

    /** The shared large footprint, for dialogs with a list or an editor inside. */
    fun show() = apply { show(fillHeight = true) }

    /** Sized to its content, for a question with two answers. */
    fun showCompact() = apply { show(fillHeight = false) }

    /**
     * Clips the content container to a specific corner radius.
     *
     * @param radiusDp The corner radius in dp (defaults to 0f).
     */
    private fun show(fillHeight: Boolean) {
        if (!fillHeight) {
            // Let the body be as tall as it needs instead of claiming the leftover height. The weight stays: there
            // is no leftover height to hand out in a dialog sized to its content, but where the content is taller
            // than the screen the weight is what makes the body give way rather than the buttons.
            contentHost.layoutParams =
                (contentHost.layoutParams as LinearLayout.LayoutParams).apply {
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                }
            root.layoutParams =
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        // Done here rather than in either setter, because a caller may add the title after the message and the
        // spacing depends on both.
        messageView?.let { body ->
            if (titleView.visibility != View.VISIBLE) return@let
            val top = body.resources.getDimensionPixelSize(R.dimen.spacing_dialog_body_under_title)
            body.setPadding(body.paddingLeft, top, body.paddingRight, body.paddingBottom)
        }
        dialog.setContentView(root)
        previewBack()
        dialog.window?.apply {
            // The rounded surface is drawn by the content's own background.
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            val metrics = activity.resources.displayMetrics
            val widest = activity.resources.getDimensionPixelSize(R.dimen.dialog_maximum_width)
            // A short screen has no height to spare for a margin above and below: the buttons may be stacked there,
            // and what is left for the content has to be worth scrolling in.
            val short = metrics.heightPixels / metrics.density < SHORT_SCREEN_DP
            val heightFraction = if (short) HEIGHT_FRACTION_SHORT else HEIGHT_FRACTION
            setLayout(
                minOf((metrics.widthPixels * WIDTH_FRACTION).toInt(), widest),
                if (fillHeight) (metrics.heightPixels * heightFraction).toInt()
                else ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.show()
    }

    private companion object {
        const val WIDTH_FRACTION = 0.92f
        const val HEIGHT_FRACTION = 0.75f
        const val HEIGHT_FRACTION_SHORT = 0.9f
        const val SHORT_SCREEN_DP = 700
    }
}

/**
 * Closes a dialog that may have outlived its screen.
 *
 * A dialog closed from the answer to a request can find its activity gone in the meantime - rotated away, or
 * restarted by a theme change - and dismissing a dialog whose window is no longer attached throws. There is nothing
 * left to close then, so nothing is done.
 */
fun Dialog.dismissIfAttached() {
    if (window?.decorView?.isAttachedToWindow == true) dismiss()
}

private const val COUNTDOWN_FILL_ALPHA = 0x38

/** The level at which a clip drawable shows all of itself. */
private const val CLIP_LEVEL_FULL = 10_000
