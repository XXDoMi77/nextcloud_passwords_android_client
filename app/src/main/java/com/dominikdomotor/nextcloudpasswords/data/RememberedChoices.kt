package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore.Link
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.util.concurrent.TimeUnit

/**
 * The entries picked by hand for a site or an app, as an account's devices share them.
 *
 * Each device adds what was chosen on it, and each choice carries the time it was made: where two devices chose
 * for the same site, the later choice stands. A site the user told the app to forget is kept as a note of when,
 * so that the forgetting reaches the other devices and their next sync does not bring the choice back; a choice
 * made after that note counts again. Such a note is dropped after [FORGOTTEN_DAYS], by when every device that is
 * still in use has seen it.
 */
object RememberedChoices {
    const val HEADER = "client.npac.links"

    /** As many as one device keeps; see [com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore]. */
    const val MAX_LINKS = 200
    const val FORGOTTEN_DAYS = 90L

    /** What is shared: the choices, oldest first, and when each forgotten site was forgotten. */
    data class Document(
        @SerializedName("links") val links: Map<String, Link> = emptyMap(),
        @SerializedName("forgotten") val forgotten: Map<String, Long> = emptyMap(),
    ) {
        fun json(): String = Gson().toJson(this)
    }

    fun parse(json: String): Document? =
        // Gson leaves out what a document does not have, and for a map that is null whatever the type says.
        runCatching { Gson().fromJson(json, Document::class.java) }
            .getOrNull()
            ?.let { read ->
                @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
                Document(
                    read.links?.filterValues { it != null }.orEmpty(),
                    read.forgotten?.filterValues { it != null }.orEmpty(),
                )
            }

    /**
     * Both documents as one. Where they disagree on a site the later choice stands, and [first]'s when they were
     * made at the same moment; a choice made before the site was last forgotten is gone.
     */
    fun merge(first: Document, second: Document, now: Long): Document {
        val expiry = now - TimeUnit.DAYS.toMillis(FORGOTTEN_DAYS)
        val links = mutableMapOf<String, Link>()
        val forgotten = sortedMapOf<String, Long>()
        (first.links.keys + second.links.keys + first.forgotten.keys + second.forgotten.keys).forEach { key ->
            val link = listOfNotNull(first.links[key], second.links[key]).maxByOrNull { it.at }
            val forgottenAt = listOfNotNull(first.forgotten[key], second.forgotten[key]).maxOrNull()
            when {
                forgottenAt != null && (link == null || link.at <= forgottenAt) ->
                    if (forgottenAt > expiry) forgotten[key] = forgottenAt
                link != null -> links[key] = link
            }
        }
        // Oldest first, as a device keeps them, and the oldest are what goes when there are too many.
        val kept = links.entries.sortedWith(compareBy({ it.value.at }, { it.key })).takeLast(MAX_LINKS)
        return Document(kept.associateTo(LinkedHashMap()) { it.key to it.value }, forgotten)
    }
}
