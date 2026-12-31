package com.dominikdomotor.nextcloudpasswords.features.autofill

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore
import com.dominikdomotor.nextcloudpasswords.data.ClientBlob
import com.dominikdomotor.nextcloudpasswords.data.RememberedChoices
import com.dominikdomotor.nextcloudpasswords.features.ClientStore
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.syncUntil
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The entries picked by hand for a site, shared between the account's devices.
 *
 * The choice is made the way the autofill picker makes it, through its store; the other device is the test,
 * reading and writing the server's copy. On an account without end-to-end encryption only: there the copy is
 * sealed with a key the test has no business holding.
 */
@RunWith(AndroidJUnit4::class)
class RememberedChoicesSyncTest {
    @Test
    fun aChoiceGoesToTheOtherDevicesTheirsComeHereAndForgettingReachesThem() =
        FeatureRun.on("remembered-choices-sync") {
            val api = PasswordsApiClient(storage)
            val files = EncryptedFileManager(InstrumentationRegistry.getInstrumentation().targetContext)
            val store = AutofillLinkStore(files)
            val autofillsBefore = files.read(Keys.AUTOFILL_LINKS).takeIf { files.isFile(Keys.AUTOFILL_LINKS) }
            val stamp = System.currentTimeMillis()
            val own = "site:uitest-own-$stamp.example"
            val other = "site:uitest-other-$stamp.example"
            val entry = storage.passwords.value.first().id
            assumeTrue("The settings are not shared on this account.", storage.settings.value.syncSettings)
            try {
                step("A choice made here is on the server after a sync") {
                    store.remember(own, entry, "found by this")
                    syncUntil { onServer(api)?.links?.get(own)?.passwordId == entry }
                }

                step("A choice another device made is used here after a sync") {
                    val theirs = checkNotNull(onServer(api))
                    put(api, theirs.copy(links = theirs.links + (other to AutofillLinkStore.Link(entry, "", System.currentTimeMillis()))))
                    syncUntil { store.linkFor(other)?.passwordId == entry }
                }

                step("Forgetting both here takes them off the server and leaves a note for the other devices") {
                    store.retainOnly(store.all().keys - setOf(own, other))
                    assertNull("A forgotten site is still offered.", store.linkFor(own))
                    syncUntil {
                        val theirs = onServer(api)
                        theirs != null &&
                            own !in theirs.links &&
                            other !in theirs.links &&
                            own in theirs.forgotten &&
                            other in theirs.forgotten
                    }
                }
            } finally {
                // As it was, here and there, without the notes of what this run forgot.
                autofillsBefore?.let { files.store(Keys.AUTOFILL_LINKS, it) } ?: files.deleteFile(Keys.AUTOFILL_LINKS)
                val keys = setOf(own, other)
                val clean = store.together().let { it.copy(links = it.links - keys, forgotten = it.forgotten - keys) }
                store.keepShared(clean)
                runCatching { put(api, clean) }
            }
        }

    /** The server's copy; null when there is none, or none this can read. */
    private fun onServer(api: PasswordsApiClient): RememberedChoices.Document? {
        val listed = ClientStore.list(api)
        val header = ClientBlob.Header.parse(listed[RememberedChoices.HEADER]) ?: return null
        assumeTrue("The account is end-to-end encrypted; its copy is sealed.", !header.sealed)
        return ClientBlob.unpack(header, header.pieceNames(RememberedChoices.HEADER).map { listed[it] })
            ?.let(RememberedChoices::parse)
    }

    private fun put(api: PasswordsApiClient, document: RememberedChoices.Document) =
        ClientStore.set(api, ClientBlob.pack(document.json()).named(RememberedChoices.HEADER))
}
