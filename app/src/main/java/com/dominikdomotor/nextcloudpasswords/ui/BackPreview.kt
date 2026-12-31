package com.dominikdomotor.nextcloudpasswords.ui

import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import com.google.android.material.R as MaterialR
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Shows the back gesture on a sheet as the start of its way out: the sheet follows the finger down a little.
 *
 * Material's own preview shrinks a sheet towards the middle of the screen, which is not how a sheet leaves, and a
 * sheet that is not cancelable, because it asks before throwing work away, got no preview at all. [onBack] is what
 * a finished gesture does; a sheet it leaves open slides back up.
 *
 * Switched on only once the sheet is showing: Material registers its own handler when the sheet is attached, and
 * of two handlers the one registered last is asked.
 */
internal fun BottomSheetDialog.slideDownWithBack(onBack: () -> Unit) {
    val callback =
        object : OnBackPressedCallback(false) {
            private val ease = DecelerateInterpolator()

            private fun sheet(): View? = findViewById(MaterialR.id.design_bottom_sheet)

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                val sheet = sheet() ?: return
                sheet.animate().cancel()
                val showing = ((sheet.parent as? View)?.height ?: sheet.height) - sheet.top
                sheet.translationY = ease.getInterpolation(backEvent.progress) * showing * SHEET_TRAVEL
            }

            override fun handleOnBackCancelled() = settle()

            override fun handleOnBackPressed() {
                onBack()
                // Left where the gesture put it when it is on its way out, so the two are one movement.
                if (isShowing) settle()
            }

            private fun settle() {
                sheet()?.animate()?.translationY(0f)?.setDuration(SETTLE_MILLIS)?.setInterpolator(ease)?.start()
            }
        }
    onBackPressedDispatcher.addCallback(callback)
    setOnShowListener { window?.decorView?.post { callback.isEnabled = true } }
}

/** How far a dialog has shrunk when the back gesture is all the way across. */
internal const val DIALOG_BACK_SCALE = 0.1f

/** How much of what shows of a sheet the gesture moves it by. */
private const val SHEET_TRAVEL = 0.25f

internal const val SETTLE_MILLIS = 150L
