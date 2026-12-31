package com.dominikdomotor.nextcloudpasswords.autofill

import com.dominikdomotor.nextcloudpasswords.GF
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.data.RememberedChoices
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * What the user did by hand the last time this site or app came up.
 *
 * Matching a credential to a login form is guesswork: an entry can be labelled anything and its url can be missing or
 * point somewhere else entirely. When the guess comes up short the user opens "Search all passwords", types something
 * to narrow the list, and picks. Both halves of that are worth keeping. The entry goes to the top of the suggestions
 * next time, and the words they typed become what the picker opens with, so a vault where nothing is named after the
 * site it belongs to still only has to be searched once per site.
 *
 * Kept in its own file rather than in the settings inside the stored document, and that is not an arbitrary choice.
 * The picker runs in the autofill process; the document is written whole by whichever process writes last, and the
 * main process writes its own in-memory copy on every sync. A link added over here would therefore survive only until
 * the next sync over there. A separate file has one writer and cannot be clobbered. It goes with everything else when
 * the user signs out, because [EncryptedFileManager.deleteAllFiles] clears the whole directory.
 *
 * There are two such files, for the same reason. The one autofill writes holds what was chosen on this device.
 * The other is the app's: what the account's other devices chose, and which sites the user said to forget, both
 * brought here by the sync; see [RememberedChoices]. Whoever reads, reads both.
 */
@Singleton
class AutofillLinkStore @Inject constructor(private val encryptedFileManager: EncryptedFileManager) {

    /**
     * One remembered target. Either half can be empty: a user can pick without typing, or type without picking.
     * [at] is when it was chosen, which decides between two devices' choices; 0 in a file from before that was kept.
     */
    data class Link(
        @SerializedName("passwordId") val passwordId: String = "",
        @SerializedName("query") val query: String = "",
        @SerializedName("at") val at: Long = 0,
    )

    /** What was remembered for [targetKey], or null when nothing was. */
    fun linkFor(targetKey: String?): Link? = targetKey?.let { all()[it] }

    /**
     * Everything remembered, on this device or on another of the account's: what autofill goes by, and what the
     * settings screen lists and clears.
     */
    fun all(): Map<String, Link> = together().links

    /**
     * Records [passwordId] and [query] as what the user did for this target.
     *
     * [knownPasswordIds] is the vault as the caller sees it, used to drop links to entries that have since been
     * deleted. It is ignored when empty, because "no passwords" is far more likely to mean the caller had not loaded
     * any than that the user deleted all of them, and acting on it would throw away every link.
     */
    fun remember(targetKey: String?, passwordId: String, query: String, knownPasswordIds: Set<String> = emptySet()) {
        if (targetKey == null || passwordId.isBlank()) return
        val links = read()
        if (knownPasswordIds.isNotEmpty()) links.entries.retainAll { it.value.passwordId in knownPasswordIds }
        // Removed before being put back so it lands at the end. Insertion order is what makes the cap below drop the
        // target the user has gone longest without choosing for, rather than an arbitrary one.
        links.remove(targetKey)
        links[targetKey] = Link(passwordId, query.trim(), System.currentTimeMillis())
        while (links.size > MAX_LINKS) links.remove(links.keys.first())
        write(links)
    }

    /**
     * Forgets everything not named in [keep], which is how the settings screen applies its removals.
     *
     * Written to the app's file and not to autofill's, which only autofill writes: each site is noted as forgotten
     * now, and that note outranks the older choice still sitting in autofill's file. It is also what the account's
     * other devices are told.
     */
    fun retainOnly(keep: Set<String>) {
        val now = System.currentTimeMillis()
        val gone = all().keys - keep
        if (gone.isEmpty()) return
        val shared = readShared()
        writeShared(shared.copy(links = shared.links - gone, forgotten = shared.forgotten + gone.associateWith { now }))
    }

    /**
     * This device's choices and the shared ones as one document, for the sync to send. Choices for an entry that
     * is still waiting to be uploaded stay out of it: the id such an entry has means nothing anywhere else.
     */
    fun together(): RememberedChoices.Document {
        val shared = readShared()
        val own = read().filterValues { !it.passwordId.startsWith(PendingPasswordStore.PENDING_ID_PREFIX) }
        return RememberedChoices.merge(RememberedChoices.Document(own), shared, System.currentTimeMillis())
    }

    /** Keeps what a sync came to. The app's side only: autofill's file is autofill's to write. */
    fun keepShared(document: RememberedChoices.Document) = writeShared(document)

    private fun readShared(): RememberedChoices.Document {
        if (!encryptedFileManager.isFile(Keys.AUTOFILL_LINKS_SHARED)) return RememberedChoices.Document()
        val json = encryptedFileManager.read(Keys.AUTOFILL_LINKS_SHARED)
        if (json == Keys.NOT_FOUND) return RememberedChoices.Document()
        return RememberedChoices.parse(json) ?: RememberedChoices.Document()
    }

    private fun writeShared(document: RememberedChoices.Document) {
        if (document == readShared()) return
        runCatching { encryptedFileManager.store(Keys.AUTOFILL_LINKS_SHARED, document.json()) }
            .onFailure { GF.println("Autofill: could not save the shared remembered choices") }
    }

    private fun read(): LinkedHashMap<String, Link> {
        if (!encryptedFileManager.isFile(Keys.AUTOFILL_LINKS)) return LinkedHashMap()
        val json = encryptedFileManager.read(Keys.AUTOFILL_LINKS)
        if (json == Keys.NOT_FOUND) return LinkedHashMap()
        return runCatching { Gson().fromJson<LinkedHashMap<String, Link>>(json, TYPE) }
            .onFailure { GF.println("Autofill: remembered choices are unreadable; carrying on without them") }
            .getOrNull() ?: LinkedHashMap()
    }

    private fun write(links: Map<String, Link>) {
        runCatching { encryptedFileManager.store(Keys.AUTOFILL_LINKS, Gson().toJson(links)) }
            .onFailure { GF.println("Autofill: could not save what was chosen for this app or site") }
    }

    private companion object {
        val TYPE = object : TypeToken<LinkedHashMap<String, Link>>() {}.type

        /**
         * Far more than anyone will reach, and there so the file cannot grow without bound.
         *
         * It is read on every fill request, and a fill request is the one thing in this app that has to be quick.
         */
        const val MAX_LINKS = RememberedChoices.MAX_LINKS
    }
}
