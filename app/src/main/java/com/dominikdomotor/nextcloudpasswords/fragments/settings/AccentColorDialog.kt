package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.app.Activity
import com.google.android.material.color.MaterialColors
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.Drawable
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.SeekBar
import androidx.core.widget.doAfterTextChanged
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.AccentColor
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog

/**
 * Picks the app's accent colour.
 *
 * The hex field and the sliders are two views of the same value, so each writes back to the other; [applying] stops
 * that becoming a loop, since setting the text fires the watcher that would move the sliders that would rewrite the
 * text.
 */
object AccentColorDialog {
    fun show(activity: Activity, current: Int, serverDefault: Int, onPick: (Int?) -> Unit) {
        val dialog = AppDialog(activity)
        val content = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_accent_color, null, false)
        val preview = content.findViewById<View>(R.id.accent_preview)
        val hex = content.findViewById<EditText>(R.id.accent_hex)
        val hue = content.findViewById<SeekBar>(R.id.accent_hue)
        val saturation = content.findViewById<SeekBar>(R.id.accent_saturation)
        val brightness = content.findViewById<SeekBar>(R.id.accent_brightness)

        preview.background = GradientDrawable().apply { cornerRadius = radiusOf(activity) }
        val sliders = listOf(hue, saturation, brightness)
        val thumbs = sliders.associateWith { bar -> thumb(dialog.context).also { bar.thumb = it.first }.second }
        hue.progressDrawable = track(dialog.context).apply { colors = HUES }
        saturation.progressDrawable = track(dialog.context)
        brightness.progressDrawable = track(dialog.context)

        /** Repaints the two tracks that depend on the colour, and each thumb with what it is standing on. */
        fun paintSliders(h: Float, s: Float, v: Float) {
            (saturation.progressDrawable as GradientDrawable).colors =
                intArrayOf(Color.HSVToColor(floatArrayOf(h, 0f, v)), Color.HSVToColor(floatArrayOf(h, 1f, v)))
            (brightness.progressDrawable as GradientDrawable).colors =
                intArrayOf(Color.BLACK, Color.HSVToColor(floatArrayOf(h, s, 1f)))
            thumbs.getValue(hue).setColor(Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
            thumbs.getValue(saturation).setColor(Color.HSVToColor(floatArrayOf(h, s, v)))
            thumbs.getValue(brightness).setColor(Color.HSVToColor(floatArrayOf(h, s, v)))
        }

        var applying = false
        var chosen = current

        fun render(color: Int, updateHex: Boolean, updateSliders: Boolean) {
            chosen = color
            applying = true
            (preview.background as GradientDrawable).setColor(color)
            if (updateHex) hex.setText(AccentColor.format(color))
            if (updateSliders) {
                val hsv = FloatArray(HSV_COMPONENTS)
                Color.colorToHSV(color, hsv)
                hue.progress = hsv[0].toInt()
                saturation.progress = (hsv[1] * PERCENT).toInt()
                brightness.progress = (hsv[2] * PERCENT).toInt()
            }
            // From the sliders and not from the colour: at no saturation or no brightness a colour has forgotten
            // its hue, and the tracks would snap to red while the hue slider still stood on blue.
            paintSliders(hue.progress.toFloat(), saturation.progress / PERCENT, brightness.progress / PERCENT)
            applying = false
        }

        val fromSliders =
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (applying) return
                    val hsv =
                        floatArrayOf(
                            hue.progress.toFloat(),
                            saturation.progress / PERCENT,
                            brightness.progress / PERCENT,
                        )
                    render(Color.HSVToColor(hsv), updateHex = true, updateSliders = false)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            }
        sliders.forEach { it.setOnSeekBarChangeListener(fromSliders) }

        hex.doAfterTextChanged { text ->
            if (applying) return@doAfterTextChanged
            // Typed values are only half-written most of the time; ignore anything that is not yet a colour.
            AccentColor.parse(text?.toString())?.let { render(it, updateHex = false, updateSliders = true) }
        }

        render(current, updateHex = true, updateSliders = true)

        dialog
            .title(R.string.accent_colour)
            .scrollingContent(content)
            // Puts the server's colour back in the picker rather than saving it, so it can still be cancelled.
            .resetButton {
                render(serverDefault, updateHex = true, updateSliders = true)
                chosen = serverDefault
            }
            .button(R.string.cancel, destructive = true)
            .button(R.string.save) {
                // Choosing the server's own colour means "follow the server" rather than pinning that value.
                onPick(chosen.takeIf { it != serverDefault })
            }
            .show()
    }

    /** A slider's track: a pill, painted end to end with the colours the slider leads to. */
    private fun track(context: Context) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.GRAY, Color.GRAY)).apply {
            cornerRadius = context.resources.getDimension(R.dimen.colour_slider_track) / 2
        }

    /**
     * A slider's thumb, and the part of it that takes the colour.
     *
     * A white disc with a thin outline, so it stands out on any colour of track and on either theme, around a disc
     * of the colour the slider is on - the thumb then shows the choice instead of covering it.
     */
    private fun thumb(context: Context): Pair<Drawable, GradientDrawable> {
        val size = context.resources.getDimensionPixelSize(R.dimen.colour_slider_thumb)
        val ring = context.resources.getDimensionPixelSize(R.dimen.colour_slider_thumb_ring)
        val outline = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutline, Color.GRAY)
        val disc =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(context.resources.getDimensionPixelSize(R.dimen.colour_slider_thumb_outline), outline)
                setSize(size, size)
            }
        val fill = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        return LayerDrawable(arrayOf(disc, fill)).apply { setLayerInset(1, ring, ring, ring, ring) } to fill
    }

    private fun radiusOf(activity: Activity) = activity.resources.getDimension(R.dimen.radius_item)

    private const val HSV_COMPONENTS = 3
    private const val PERCENT = 100f
    private const val HUE_STOPS = 13
    private const val HUE_STEP = 30f

    /** The rainbow behind the hue slider, so the control shows what it selects. */
    private val HUES = IntArray(HUE_STOPS) { Color.HSVToColor(floatArrayOf(it * HUE_STEP, 1f, 1f)) }
}
