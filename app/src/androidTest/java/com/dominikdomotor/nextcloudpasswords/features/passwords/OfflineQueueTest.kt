package com.dominikdomotor.nextcloudpasswords.features.passwords

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.ui.PasswordStatus
import com.dominikdomotor.nextcloudpasswords.ui.PullToRefreshLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Creates a password with the device offline, and checks that it waits on the device and is uploaded afterwards.
 *
 * The network is switched off and on for real, through the shell, so what fails is an actual request. The device
 * is put back online whatever happens in between.
 */
@RunWith(AndroidJUnit4::class)
class OfflineQueueTest {
    @Test
    fun aPasswordCreatedOfflineWaitsAndIsUploaded() =
        FeatureRun.on("offline-queue") {
            val label = "uitest-offline-${System.currentTimeMillis()}"
            try {
                step("Go offline") {
                    network(on = false)
                    assertTrue("The device is still online.", app.waitUntil(NETWORK_WAIT_MILLIS) { !online() })
                }

                step("Create a password without a connection") {
                    fillAndSaveNewPassword(label, "offline.user", "Ui-Test-Offline-1")
                    val queued = waitForStored(label) { PendingPasswordStore.isPending(it) }
                    assertNotNull("The password was not kept on the device.", queued)
                    assertEquals(PasswordStatus.PENDING, PasswordStatus.from(queued!!.status))
                }

                step("It can be opened while it waits") {
                    openEntry(label)
                    assertEquals("Ui-Test-Offline-1", waitForStored(label)!!.password)
                    assertNull("A waiting entry offers sharing.", app.findOnAnyWindow(R.id.add_share_recipient))
                }
            } finally {
                network(on = true)
            }

            step("Come back online") {
                if (app.dialogRoot() != null) app.closeDialog()
                assertTrue("The device did not come back online.", app.waitUntil(NETWORK_WAIT_MILLIS) { online() })
            }

            step("The next sync uploads it") {
                // A pull on the list. More than once if need be: the first can still land before name lookups work.
                var uploaded = false
                repeat(SYNC_ATTEMPTS) {
                    if (uploaded) return@repeat
                    app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
                    uploaded = waitForStored(label) { !PendingPasswordStore.isPending(it) } != null
                }
                assertTrue("The waiting password was never uploaded.", uploaded)
                assertEquals(1, storage.passwords.value.count { it.label == label })
            }

            step("Delete it") {
                openEntry(label)
                deleteOpenEntry(label)
            }
        }

    @Test
    fun aWaitingPasswordCanBeEditedAndDeleted() =
        FeatureRun.on("offline-queue-edit-and-delete") {
            val stamp = System.currentTimeMillis()
            val kept = "uitest-offline-kept-$stamp"
            val dropped = "uitest-offline-dropped-$stamp"
            try {
                step("Go offline") {
                    network(on = false)
                    assertTrue("The device is still online.", app.waitUntil(NETWORK_WAIT_MILLIS) { !online() })
                }

                step("Create two passwords without a connection") {
                    fillAndSaveNewPassword(kept, "first.user", "Ui-Test-Offline-2")
                    assertNotNull(waitForStored(kept) { PendingPasswordStore.isPending(it) })
                    fillAndSaveNewPassword(dropped, "dropped.user", "Ui-Test-Offline-3")
                    assertNotNull(waitForStored(dropped) { PendingPasswordStore.isPending(it) })
                }

                step("Edit one while it waits") {
                    openEntry(kept)
                    app.clickDescription(app.string(R.string.edit_password))
                    app.type(app.fieldWithHint(app.string(R.string.username)), "second.user")
                    app.clickDescription(app.string(R.string.edit_password))
                    val edited = waitForStored(kept) { it.username == "second.user" }
                    assertNotNull("The edit did not reach the waiting entry.", edited)
                    assertTrue("Editing a waiting entry took it out of the queue.", PendingPasswordStore.isPending(edited!!))
                    assertEquals(1, storage.passwords.value.count { it.label == kept })
                }

                step("Delete the other while it waits") {
                    if (app.dialogRoot() != null) app.closeDialog()
                    openEntry(dropped)
                    deleteOpenEntry(dropped)
                }
            } finally {
                network(on = true)
            }

            step("Come back online") {
                if (app.dialogRoot() != null) app.closeDialog()
                assertTrue("The device did not come back online.", app.waitUntil(NETWORK_WAIT_MILLIS) { online() })
            }

            step("The edited one is uploaded as edited, the deleted one is not") {
                var uploaded = false
                repeat(SYNC_ATTEMPTS) {
                    if (uploaded) return@repeat
                    app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
                    uploaded = waitForStored(kept) { !PendingPasswordStore.isPending(it) } != null
                }
                assertTrue("The waiting password was never uploaded.", uploaded)
                assertEquals("second.user", waitForStored(kept)!!.username)
                assertTrue("The deleted entry came back from the server.", storage.passwords.value.none { it.label == dropped })
            }

            step("Delete it") {
                openEntry(kept)
                deleteOpenEntry(kept)
            }
        }

    private fun network(on: Boolean) {
        val state = if (on) "enable" else "disable"
        shell("svc wifi $state")
        shell("svc data $state")
    }

    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun online(): Boolean {
        val context: Context = ApplicationProvider.getApplicationContext()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        // A network with internet, checked or not: the emulator can take minutes to mark it as checked, and the sync
        // below is retried anyway.
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private companion object {
        const val NETWORK_WAIT_MILLIS = 60_000L
        const val SYNC_ATTEMPTS = 3
    }
}
