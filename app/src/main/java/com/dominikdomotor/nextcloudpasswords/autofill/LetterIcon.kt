package com.dominikdomotor.nextcloudpasswords.autofill

import com.dominikdomotor.nextcloudpasswords.data.Domains
import java.net.URI
import java.security.MessageDigest

/**
 * The icon the Passwords server makes for an entry whose site it finds no icon for: a letter in a colour that
 * comes from the letter, on a pale wash of the same colour.
 *
 * Made here as well, the server's way, for an entry whose icon has not reached this device yet, so that a
 * suggestion looks the same before and after the download. The letter is the first character of what the server
 * is asked about, the site's domain or else the entry's name. The colour is Nextcloud's own for a guest's
 * avatar: eighteen steps from pink over yellow to blue and back, picked by the letter's MD5.
 *
 * For a site the server can look up but finds no icon on, it colours by the whole domain instead. Whether it
 * can is not known here, so such an entry gets the right letter in what may be another of the eighteen colours
 * until its icon arrives.
 */
internal object LetterIcon {
    /** The letter for an entry with this address and name; "?" for one with neither. */
    fun letterFor(url: String, label: String): String {
        val domain = Domains.registrableDomain(runCatching { URI(url.trim()).host }.getOrNull())
        return (domain ?: label.trim()).take(1).ifEmpty { "?" }
    }

    /** The colour of [letter], as 0xRRGGBB. Capitals and small letters share one. */
    fun color(letter: String): Int {
        val digest = MessageDigest.getInstance("MD5").digest("${letter.lowercase()} (guest)".toByteArray())
        val sum = digest.sumOf { byte -> (byte.toInt() and 0xff).let { (it shr 4) + (it and 0x0f) } }
        return PALETTE[sum % PALETTE.size]
    }

    /** [color] at one part in ten over white, which is what the letter stands on. */
    fun background(color: Int): Int =
        listOf(color shr 16 and 0xff, color shr 8 and 0xff, color and 0xff).fold(0) { rgb, channel ->
            (rgb shl 8) or (0.9 * 255 + 0.1 * channel).toInt()
        }

    private const val STEPS = 6

    private val PALETTE: List<Int> = run {
        val red = listOf(182, 70, 157)
        val yellow = listOf(221, 203, 85)
        val blue = listOf(0, 130, 201)
        listOf(red to yellow, yellow to blue, blue to red).flatMap { (from, to) ->
            (0 until STEPS).map { step ->
                from.zip(to).fold(0) { rgb, (a, b) -> (rgb shl 8) or (a + (b - a).toDouble() / STEPS * step).toInt() }
            }
        }
    }
}
