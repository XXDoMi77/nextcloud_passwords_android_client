package com.dominikdomotor.nextcloudpasswords.autofill

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.data.RememberedChoices
import com.dominikdomotor.nextcloudpasswords.managers.EncryptedFileManager
import com.dominikdomotor.nextcloudpasswords.managers.Keys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two files behind the remembered choices, on a device because they are encrypted with a key only a device
 * has. What was in them before is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class AutofillLinkStoreTest {
    private val files = EncryptedFileManager(InstrumentationRegistry.getInstrumentation().targetContext)
    private val store = AutofillLinkStore(files)
    private val names = listOf(Keys.AUTOFILL_LINKS, Keys.AUTOFILL_LINKS_SHARED)
    private lateinit var before: List<String?>

    @Before
    fun setAside() {
        before = names.map { name -> files.read(name).takeIf { files.isFile(name) } }
        names.forEach(files::deleteFile)
    }

    @After
    fun putBack() = names.zip(before).forEach { (name, content) -> content?.let { files.store(name, it) } ?: files.deleteFile(name) }

    @Test
    fun aChoiceMadeHereIsReadBackAndSent() {
        store.remember(SITE, "entry-1", " mail ")
        assertEquals("entry-1", store.linkFor(SITE)?.passwordId)
        assertEquals("mail", store.linkFor(SITE)?.query)
        assertTrue(store.together().links.getValue(SITE).at > 0)
    }

    @Test
    fun forgettingLeavesAutofillsFileAloneAndStillHides() {
        store.remember(SITE, "entry-1", "")
        val autofills = files.read(Keys.AUTOFILL_LINKS)
        Thread.sleep(2)
        store.retainOnly(emptySet())

        assertEquals(autofills, files.read(Keys.AUTOFILL_LINKS))
        assertNull(store.linkFor(SITE))
        assertTrue(SITE in store.together().forgotten)

        // Chosen again afterwards, it counts again.
        Thread.sleep(2)
        store.remember(SITE, "entry-2", "")
        assertEquals("entry-2", store.linkFor(SITE)?.passwordId)
    }

    @Test
    fun whatAnotherDeviceChoseIsUsedUntilThisOneChoosesLater() {
        val other = AutofillLinkStore.Link("theirs", "", System.currentTimeMillis())
        store.keepShared(RememberedChoices.Document(mapOf(SITE to other, APP to other)))
        assertEquals("theirs", store.linkFor(SITE)?.passwordId)

        Thread.sleep(2)
        store.remember(SITE, "mine", "")
        assertEquals("mine", store.linkFor(SITE)?.passwordId)
        assertEquals("theirs", store.linkFor(APP)?.passwordId)
    }

    @Test
    fun aChoiceForAnEntryStillWaitingToBeUploadedStaysHere() {
        store.remember(SITE, PendingPasswordStore.PENDING_ID_PREFIX + "x", "")
        assertFalse(SITE in store.together().links)
    }

    private companion object {
        const val SITE = "site:store-test.example"
        const val APP = "app:com.example.storetest"
    }
}
