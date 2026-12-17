package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.credentials.provider.CallingAppInfo

/**
 * Who is asking for a passkey, as far as it can be trusted.
 *
 * A website never asks itself: its browser does, and says which site it is asking for. That is only worth
 * believing from a real browser, so the caller is checked against the list of browsers Google publishes for this
 * purpose, by package and signing certificate. The copy shipped here is a snapshot and has to be refreshed.
 *
 * Anything else is an app asking on its own behalf. Those are refused for now: an app has to be matched to the
 * site through the site's published list of apps, and this trial does not do that check yet.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCaller private constructor(val origin: String) {
    val host: String?
        get() = Uri.parse(origin).host

    /**
     * Whether the page may use passkeys of [rpId]: its own host, or a parent of it.
     *
     * The browser has checked this already. Checked again because the answer decides whose key signs.
     */
    fun mayUse(rpId: String): Boolean {
        val pageHost = host ?: return false
        return origin.startsWith("https://") && (pageHost == rpId || pageHost.endsWith(".$rpId"))
    }

    companion object {
        /** The caller, or null for one whose word about the site it asks for cannot be taken. */
        fun of(context: Context, info: CallingAppInfo): PasskeyCaller? {
            if (!info.isOriginPopulated()) return null
            val browsers = context.assets.open(BROWSERS_ASSET).bufferedReader().use { it.readText() }
            // Throws for a caller that names an origin without being on the list.
            val origin = runCatching { info.getOrigin(browsers) }.getOrNull() ?: return null
            return PasskeyCaller(origin.trimEnd('/'))
        }

        private const val BROWSERS_ASSET = "passkey_browsers.json"
    }
}
