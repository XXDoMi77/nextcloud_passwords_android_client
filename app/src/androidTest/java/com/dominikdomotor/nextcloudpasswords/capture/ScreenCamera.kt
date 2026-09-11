package com.dominikdomotor.nextcloudpasswords.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import java.io.File

/**
 * Draws the screen, and the dialog over it, into a PNG.
 *
 * Drawn from inside the app rather than captured by the system: the app's windows are marked secure, and a system
 * screenshot of a secure window is black. The decor view is rendered into a bitmap, and if a dialog or sheet is up its
 * decor is rendered too and composited over a scrim, which is what the eye sees. Being a drawing, it holds the app's
 * window only - no status bar, no keyboard, no gesture pill.
 */
class ScreenCamera(private val dir: File, private val driver: AppDriver) {
    fun shoot(name: String, withDialog: Boolean = false) {
        // A beat between the last action and the picture, for whatever is still settling - a ripple fading, a list
        // finishing its layout, a sheet at the end of its slide. A margin rather than a wait.
        Thread.sleep(SETTLE_MILLIS)
        lateinit var picture: Bitmap
        AppDriver.onMain {
            picture = draw(driver.decor)
            if (withDialog) {
                val dialog = checkNotNull(driver.dialogRoot()) { "no dialog to photograph for $name" }
                val at = IntArray(2)
                dialog.getLocationOnScreen(at)
                Canvas(picture).apply {
                    drawColor(DIM)
                    drawBitmap(draw(dialog), at[0].toFloat(), at[1].toFloat(), null)
                }
            }
        }
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
    }

    private fun draw(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private companion object {
        const val SETTLE_MILLIS = 250L
        const val PNG_QUALITY = 100

        /** Roughly the scrim a Material dialog draws over the activity. */
        val DIM = Color.argb(0x60, 0, 0, 0)
    }
}
