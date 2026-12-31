package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeMode
import com.dominikdomotor.nextcloudpasswords.dataclasses.ThemeSeedSource
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The settings an account shares between its devices, and how they travel.
 *
 * They are kept in the Passwords app's own store for client settings, which holds short strings by name: 128
 * characters a value. So the settings are written as one JSON object, compressed, and cut into numbered pieces
 * beside a header that says how many there are. That store is not end-to-end encrypted, which is why nothing
 * that is a secret or belongs to one device is in [KEYS]: not the login, not the passphrase, not the app lock.
 *
 * Two devices are reconciled setting by setting against [Settings.settingsSyncBase], what both last agreed on:
 * a setting changed here since then is kept, every other one is taken from the server. Settings this version
 * does not know are carried along untouched, so an older installation does not strip a newer one's.
 */
object SettingsSync {
    /** The settings that are shared, by the names they are stored under. */
    val KEYS =
        listOf(
            "passwordLength",
            "includeSymbols",
            "includedSymbolCharacters",
            "excludeSimilarCharacters",
            "similarCharacters",
            "expandBottomSheet",
            "animateSearchResults",
            "showCounts",
            "tagPasskeys",
            "floatingSearchButton",
            "passwordViews",
            "passwordViewsRevision",
            "defaultPasswordView",
            "passwordViewsAtTop",
            "rememberPasswordView",
            "inlineAutofillSuggestions",
            "autofillManualFallback",
            "autofillMatchRelatedSites",
            "autofillWordsRevision",
            "autofillUsernameWords",
            "autofillPasswordWords",
            "autofillBlockedApps",
            "allowScreenshots",
            "hidePasswords",
            "clearClipboard",
            "clipboardClearSeconds",
            "accentColorOverride",
            "themeSeedSource",
            "themeMode",
            "tintedText",
        )

    /** Counters of what an update has already added to a list; they say nothing about what the user chose. */
    private val REVISIONS = setOf("passwordViewsRevision", "autofillWordsRevision")

    const val HEADER = "client.npac.settings"
    private const val VERSION = "1"

    /** Under the store's 128 for a value, with room to spare. */
    private const val PIECE = 120

    private val gson = Gson()

    /** What to do about the settings, given both sides. */
    sealed interface Step {
        /** Both sides agree already; [values] is what they agree on. */
        data class Keep(val values: JsonObject) : Step

        /** The server gets [values]; this device already has them. */
        data class Push(val values: JsonObject) : Step

        /** This device takes [values], and the server too where [push] says it does not have them yet. */
        data class Apply(val values: JsonObject, val push: Boolean) : Step

        /** Both sides have settings and nothing says which are newer: the user has to choose. */
        data object Ask : Step
    }

    /** The shared settings of [settings], as they are stored. */
    fun snapshot(settings: Settings): JsonObject {
        val all = gson.toJsonTree(settings).asJsonObject
        return JsonObject().apply { KEYS.forEach { key -> all.get(key)?.let { add(key, it) } } }
    }

    fun parse(json: String): JsonObject? =
        runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()?.takeIf { json.isNotBlank() }

    /** Whether [local] is what a new installation starts with. */
    fun isUntouched(local: JsonObject): Boolean {
        val fresh = snapshot(Settings())
        return KEYS.filterNot { it in REVISIONS }.all { local.get(it) == fresh.get(it) }
    }

    /** The settings on which [local] and [remote] differ, by name, for telling the user what a choice changes. */
    fun differing(local: JsonObject, remote: JsonObject): List<String> =
        KEYS.filterNot { it in REVISIONS }.filter { remote.has(it) && remote.get(it) != local.get(it) }

    fun plan(base: JsonObject?, local: JsonObject, remote: JsonObject?): Step {
        if (remote == null) return Step.Push(local)
        if (base == null) {
            val complete = merge(local, local, remote)
            return when {
                known(complete) == local -> Step.Keep(complete)
                isUntouched(local) -> Step.Apply(complete, push = complete != remote)
                else -> Step.Ask
            }
        }
        val merged = merge(base, local, remote)
        return when {
            merged != remote -> Step.Apply(merged, push = true)
            known(merged) == local -> Step.Keep(merged)
            else -> Step.Apply(merged, push = false)
        }
    }

    /** [remote], with every setting that was changed here since [base] put over it. */
    fun merge(base: JsonObject, local: JsonObject, remote: JsonObject): JsonObject =
        remote.deepCopy().apply {
            KEYS.forEach { key ->
                val here = local.get(key) ?: return@forEach
                if (!has(key) || here != base.get(key)) add(key, here)
            }
        }

    /**
     * What in [values] is news to a device whose settings were [local] when they were compared: the part to put
     * into its settings.
     *
     * Only that part. The comparison is followed by a trip to the server, and a setting the user changes
     * meanwhile must not be put back to what it was when the trip began.
     */
    fun incoming(local: JsonObject, values: JsonObject): JsonObject =
        JsonObject().apply { KEYS.forEach { key -> values.get(key)?.takeIf { it != local.get(key) }?.let { add(key, it) } } }

    /** [values] with the settings of this device put over them: what is sent when the user keeps this device's. */
    fun overwrite(values: JsonObject, local: JsonObject): JsonObject =
        values.deepCopy().apply { KEYS.forEach { key -> local.get(key)?.let { add(key, it) } } }

    private fun known(values: JsonObject): JsonObject =
        JsonObject().apply { KEYS.forEach { key -> values.get(key)?.let { add(key, it) } } }

    /**
     * Puts [values] into [target].
     *
     * A value this version cannot read, a view or a theme a newer one added, is left as it is here. Gson fills
     * what it cannot read with null whatever the type says, so every such value is looked at before it is used.
     */
    @Suppress("USELESS_CAST", "UNNECESSARY_NOT_NULL_ASSERTION", "SENSELESS_COMPARISON", "USELESS_ELVIS")
    fun applyTo(target: Settings, values: JsonObject) {
        val current = gson.toJsonTree(target).asJsonObject
        KEYS.forEach { key -> values.get(key)?.takeUnless { it.isJsonNull }?.let { current.add(key, it) } }
        val read = runCatching { gson.fromJson(current, Settings::class.java) }.getOrNull() ?: return
        target.passwordLength = read.passwordLength
        target.includedSymbolsQuantity = read.includedSymbolsQuantity
        target.includedSymbols = (read.includedSymbols as String?) ?: target.includedSymbols
        target.excludeSimilarCharacters = read.excludeSimilarCharacters
        target.similarCharacters = (read.similarCharacters as String?) ?: target.similarCharacters
        target.expandBottomSheet = read.expandBottomSheet
        target.animateSearchResults = read.animateSearchResults
        target.showCounts = read.showCounts
        target.tagPasskeys = read.tagPasskeys
        target.floatingSearchButton = read.floatingSearchButton
        target.passwordViews =
            (read.passwordViews as List<PasswordView?>?)?.filterNotNull() ?: target.passwordViews
        target.passwordViewsRevision = read.passwordViewsRevision
        target.defaultPasswordView = (read.defaultPasswordView as PasswordView?) ?: target.defaultPasswordView
        target.passwordViewsAtTop = read.passwordViewsAtTop
        target.rememberPasswordView = read.rememberPasswordView
        target.inlineAutofillSuggestions = read.inlineAutofillSuggestions
        target.autofillManualFallback = read.autofillManualFallback
        target.autofillMatchRelatedSites = read.autofillMatchRelatedSites
        target.autofillWordsRevision = read.autofillWordsRevision
        target.autofillUsernameWords =
            (read.autofillUsernameWords as List<String?>?)?.filterNotNull() ?: target.autofillUsernameWords
        target.autofillPasswordWords =
            (read.autofillPasswordWords as List<String?>?)?.filterNotNull() ?: target.autofillPasswordWords
        target.autofillBlockedApps =
            (read.autofillBlockedApps as List<String?>?)?.filterNotNull() ?: target.autofillBlockedApps
        target.allowScreenshots = read.allowScreenshots
        target.hidePasswords = read.hidePasswords
        target.clearClipboard = read.clearClipboard
        target.clipboardClearSeconds = read.clipboardClearSeconds
        target.accentColorOverride = (read.accentColorOverride as String?) ?: target.accentColorOverride
        target.themeSeedSource = (read.themeSeedSource as ThemeSeedSource?) ?: target.themeSeedSource
        target.themeMode = (read.themeMode as ThemeMode?) ?: target.themeMode
        target.tintedText = read.tintedText
    }

    /** The names and values to store for [values]: the header and the pieces. */
    fun encode(values: JsonObject): Map<String, String> {
        val packed = ByteArrayOutputStream()
        GZIPOutputStream(packed).use { it.write(gson.toJson(values).toByteArray()) }
        val pieces = Base64.getEncoder().encodeToString(packed.toByteArray()).chunked(PIECE)
        return mapOf(HEADER to "$VERSION:${pieces.size}") +
            pieces.mapIndexed { index, piece -> "$HEADER.$index" to piece }
    }

    /** What reading the store came to. */
    sealed interface Stored {
        /** No installation has stored settings for this account yet. */
        data object Nothing : Stored

        /** There is something, and it cannot be read: half written, or from a version to come. Left alone. */
        data object Unreadable : Stored

        data class Values(val values: JsonObject) : Stored
    }

    /** Reads the settings back out of [listed], the account's client settings by name. */
    fun decode(listed: Map<String, Any?>): Stored {
        val header = listed[HEADER] as? String ?: return Stored.Nothing
        val parts = header.split(":")
        val count = parts.getOrNull(1)?.toIntOrNull()
        if (parts.firstOrNull() != VERSION || count == null) return Stored.Unreadable
        val pieces = (0 until count).map { listed["$HEADER.$it"] as? String ?: return Stored.Unreadable }
        return runCatching {
                val packed = Base64.getDecoder().decode(pieces.joinToString(""))
                val json = GZIPInputStream(packed.inputStream()).use { it.readBytes().decodeToString() }
                Stored.Values(JsonParser.parseString(json).asJsonObject)
            }
            .getOrDefault(Stored.Unreadable)
    }

    /** The pieces among [listed], what the store holds now, that it no longer needs once it holds [encoded]. */
    fun leftOver(listed: Map<String, Any?>, encoded: Map<String, String>): List<String> =
        listed.keys.filter { it.startsWith("$HEADER.") && it !in encoded }
}
