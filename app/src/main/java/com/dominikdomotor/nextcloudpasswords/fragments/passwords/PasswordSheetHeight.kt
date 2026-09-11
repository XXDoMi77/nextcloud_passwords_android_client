package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import android.view.View
import android.view.ViewGroup
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Opens a password sheet at the height the `expandBottomSheet` setting asks for.
 *
 * Shared because the two sheets are the same card to a user - the same rows, in the same layout, one filled in and one
 * empty - so "expand the card" has to mean the same thing for both. The details sheet expanded unconditionally, which
 * left the setting looking as though it only applied to the create sheet.
 *
 * Must be called after `setContentView`: the sheet's own frame is what Material wraps the content in, so it does not
 * exist until there is content.
 */
internal fun BottomSheetDialog.openAtHeightFor(settings: Settings): BottomSheetBehavior<View> {
    val sheet =
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?: error("The sheet has no content yet, so there is nothing to size")

    // Full height even when it opens collapsed, so dragging it up reaches the top of the screen instead of stopping
    // at whatever the content happens to measure.
    sheet.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT

    return BottomSheetBehavior.from(sheet).apply {
        if (settings.expandBottomSheet) {
            state = BottomSheetBehavior.STATE_EXPANDED
        } else {
            peekHeight = (context.resources.displayMetrics.heightPixels * COLLAPSED_FRACTION).toInt()
            state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }
}

/** How much of the screen a collapsed sheet takes: enough to show the first few rows without hiding the list behind. */
private const val COLLAPSED_FRACTION = 0.6
