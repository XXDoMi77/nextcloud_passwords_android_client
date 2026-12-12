package com.dominikdomotor.nextcloudpasswords.features

import android.widget.ListView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.shares.SharesItem
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Shares a password with another account, checks that the server has acted on it, and takes the share back.
 *
 * The part worth a test is "acted on". Sharing only records the share; the recipient's copy is made by a job on the
 * server, which the app asks for straight after sharing. Until that job has run the share is marked as pending, so a
 * share that stops being pending within seconds, rather than at the server's next cron tick, is the evidence that the
 * request did its work.
 *
 * Needs a second account on the same server, named with the runner argument `recipient` (its login). Guarded and
 * photographed as [FeatureRun] describes.
 */
@RunWith(AndroidJUnit4::class)
class SharingTest {
    @Test
    fun aPasswordIsSharedProcessedAndUnshared() {
        val recipient = FeatureRun.argument("recipient")
        assumeTrue("No `recipient` argument: nobody to share with.", !recipient.isNullOrBlank())

        FeatureRun.on("sharing") {
            val label = "uitest-share-${System.currentTimeMillis()}"
            val password = step("Create a password to share") { createPassword(label, "share.user", "Ui-Test-Share-1") }

            fun share(): SharesItem? =
                storage.shares.value.firstOrNull { it.password == password.id && it.receiver.id == recipient }

            step("Search for the recipient") {
                openEntry(label)
                app.clickOnAnyWindow(R.id.add_share_recipient)
                assertTrue(
                    "The recipient search never opened.",
                    app.waitUntil { app.findOnAnyWindow(R.id.share_recipient_search) != null },
                )
                val search = app.findOnAnyWindow(R.id.share_recipient_search) as android.widget.EditText
                app.type(search, recipient!!)
                assertTrue(
                    "Searching for '$recipient' found nobody.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { recipientRow(this, recipient) >= 0 },
                )
            }

            step("Share with the recipient") {
                val list = app.findOnAnyWindow(R.id.share_recipient_list) as ListView
                val row = recipientRow(this, recipient!!)
                com.dominikdomotor.nextcloudpasswords.capture.AppDriver.onMain {
                    list.performItemClick(list.getChildAt(row - list.firstVisiblePosition), row, list.getItemIdAtPosition(row))
                }
                assertTrue("Sharing did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.share)) })
                app.clickButton(app.string(R.string.share))
                assertTrue(
                    "No share with '$recipient' came back from the server.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { share() != null },
                )
            }

            step("The server has processed the share") {
                assertTrue(
                    "The share was still pending after ${FeatureRun.SERVER_WAIT_MILLIS / 1000}s: the server's sharing " +
                        "job did not run when asked.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { share()?.updatePending == false },
                )
                assertTrue(
                    "The share row does not show the recipient.",
                    app.waitUntil { app.findOnAnyWindow(R.id.delete_share) != null },
                )
            }

            step("Stop sharing") {
                assertNotNull(share())
                app.clickOnAnyWindow(R.id.delete_share)
                assertTrue("Unsharing did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
                app.clickButton(app.string(R.string.yes))
                assertTrue(
                    "The share is still there after revoking it.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { share() == null },
                )
            }

            step("Delete the password") {
                // Back out of whatever is still open over the list, then start from the list.
                repeat(3) { if (app.dialogRoot() != null) runCatching { app.closeDialog() } }
                openEntry(label)
                deleteOpenEntry(label)
            }
        }
    }

    /** Where the suggestion for [recipient] sits in the list, or -1 while it is not there. */
    private fun recipientRow(run: FeatureRun, recipient: String): Int {
        val list = run.app.findOnAnyWindow(R.id.share_recipient_list) as? ListView ?: return -1
        var at = -1
        com.dominikdomotor.nextcloudpasswords.capture.AppDriver.onMain {
            val adapter = list.adapter ?: return@onMain
            for (i in 0 until adapter.count) {
                if (adapter.getItem(i).toString().contains(recipient, ignoreCase = true)) {
                    at = i
                    break
                }
            }
        }
        return at
    }
}
