package com.dominikdomotor.nextcloudpasswords.ui

import android.net.Uri

/**
 * The optional donation: where it starts, and how the way back from it is recognised.
 *
 * The app opens [START_URL] rather than the payment provider's own address, so that address can change without a
 * release. After paying or cancelling, the provider sends the browser to one of two pages on the same host, which
 * Android hands to this app where the link is verified; the pages also offer a button with the `npac:` form for
 * installs where it is not.
 *
 * A donation unlocks nothing, and nothing in a return address is trusted: it only decides whether to say thank you.
 */
object Donation {
    const val HOST = "npac.dominikdomotor.com"
    const val START_URL = "https://$HOST/donate"

    /** Set on the intent that brings the app forward after a completed donation. */
    const val EXTRA_THANKS = "donation_thanks"

    enum class Outcome {
        THANKS,
        CANCELLED,
    }

    fun outcomeOf(uri: Uri?): Outcome? = outcomeOf(uri?.scheme, uri?.host, uri?.path)

    /** Split out so the rule can be tested without an Android `Uri`. */
    fun outcomeOf(scheme: String?, host: String?, path: String?): Outcome? {
        val step =
            when {
                scheme == "https" && host == HOST -> path?.removePrefix("/donate")?.takeIf { it != path }
                scheme == "npac" && host == "donate" -> path
                else -> null
            }
        return when (step?.trimEnd('/')) {
            "/thanks" -> Outcome.THANKS
            "/cancelled" -> Outcome.CANCELLED
            else -> null
        }
    }
}
