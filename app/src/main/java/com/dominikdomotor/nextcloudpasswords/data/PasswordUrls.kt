package com.dominikdomotor.nextcloudpasswords.data

import java.net.URI

/**
 * The address of an entry: a web address, or the app a login belongs to.
 *
 * An app has no web address, so its login is stored as `androidapp://` and the package name. Other password managers
 * write the same form, which keeps such an entry meaningful outside this app.
 */
internal object PasswordUrls {
    /** What the address field offers to start from, since nearly every address begins with it. */
    const val WEB_PREFIX = "https://"
    private const val APP_PREFIX = "androidapp://"

    fun forApp(packageName: String): String = APP_PREFIX + packageName

    /** The package an `androidapp://` address names, or null for any other address. */
    fun appPackage(url: String): String? =
        url.trim()
            .takeIf { it.startsWith(APP_PREFIX, ignoreCase = true) }
            ?.substring(APP_PREFIX.length)
            ?.substringBefore('/')
            ?.takeIf(String::isNotBlank)

    /**
     * What is stored for what was typed.
     *
     * Nothing for a prefix left on its own, and `https://` in front of an address typed without a scheme: "example.com"
     * is plainly meant as one.
     */
    fun normalize(entered: String): String {
        val value = entered.trim()
        if (value.isEmpty() || value.equals(WEB_PREFIX, ignoreCase = true) || value.equals("http://", ignoreCase = true)) {
            return ""
        }
        return if ("://" in value) value else WEB_PREFIX + value
    }

    /** Whether a normalised address can be stored: empty, an app, or a web address with a host. */
    fun isValid(url: String): Boolean {
        if (url.isEmpty() || appPackage(url) != null) return true
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
            !uri.host.isNullOrBlank()
    }
}
