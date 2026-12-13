package com.dominikdomotor.nextcloudpasswords.features.settings

import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.ui.Donation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The donation row and the way back from the donation page. The page itself is never opened: the request for it is
 * caught, since paying is between the user, the browser and the provider.
 */
@RunWith(AndroidJUnit4::class)
class DonationTest {
    @Test
    fun theRowAsksForTheDonationPageAndTheReturnSaysThanks() =
        FeatureRun.on("donation") {
            val instrumentation = InstrumentationRegistry.getInstrumentation()

            step("The settings offer the donation just above signing out") {
                app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
                app.scrollIntoView(R.id.logoutSetting)
                assertTrue("The row is not there.", app.waitUntil { app.shown(R.id.donateSetting) })
                var donateBottom = 0
                var logoutTop = 0
                app.act(R.id.donateSetting) { donateBottom = IntArray(2).also(it::getLocationInWindow)[1] + it.height }
                app.act(R.id.logoutSetting) { logoutTop = IntArray(2).also(it::getLocationInWindow)[1] }
                assertTrue("The row is not directly above signing out.", donateBottom <= logoutTop)
            }

            step("Tapping it asks the browser for the donation page") {
                val pages =
                    IntentFilter(Intent.ACTION_VIEW).apply {
                        addDataScheme("https")
                        addDataAuthority(Donation.HOST, null)
                    }
                val monitor = instrumentation.addMonitor(pages, Instrumentation.ActivityResult(0, null), true)
                try {
                    app.click(R.id.donateSetting)
                    assertTrue("Nothing was asked of the browser.", app.waitUntil { monitor.hits == 1 })
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                assertEquals("https://${Donation.HOST}/donate", Donation.START_URL)
            }

            step("The two return pages and their app form open this app, the donation page does not") {
                val packages = instrumentation.targetContext.packageManager
                fun opener(link: String) =
                    packages.resolveActivity(returning(link), 0)?.activityInfo?.name?.substringAfterLast('.')
                assertEquals("DonateReturnActivity", opener("npac://donate/thanks"))
                assertEquals("DonateReturnActivity", opener("npac://donate/cancelled"))
                assertEquals("DonateReturnActivity", opener("https://${Donation.HOST}/donate/thanks?amt=5"))
                assertEquals("DonateReturnActivity", opener("https://${Donation.HOST}/donate/cancelled"))
                assertEquals(null, opener(Donation.START_URL))
            }

            step("Coming back from a completed donation says thank you") {
                arrive(Intent().putExtra(Donation.EXTRA_THANKS, true))
                val title = app.string(R.string.donation_thanks_title)
                assertTrue("No thanks were given.", app.waitUntil { app.shownTextOnAnyWindow(title) })
            }

            step("The thanks close, and coming back from a cancelled one says nothing") {
                val title = app.string(R.string.donation_thanks_title)
                app.clickButton(app.string(R.string.close))
                assertTrue("The thanks stayed.", app.waitUntil { !app.shownTextOnAnyWindow(title) })
                arrive(Intent())
                Thread.sleep(SETTLE_MILLIS)
                assertFalse("Thanks were given for nothing.", app.shownTextOnAnyWindow(title))
            }
        }

    /**
     * What [com.dominikdomotor.nextcloudpasswords.activities.DonateReturnActivity] hands the main screen. Handed over
     * directly: sending it through the system leaves the test's own record of the screen stale on the API 37 emulator.
     */
    private fun FeatureRun.arrive(intent: Intent) =
        app.scenario.onActivity { (it as OverviewActivity).thankForDonation(intent) }

    private fun returning(link: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse(link))
            .setPackage(InstrumentationRegistry.getInstrumentation().targetContext.packageName)

    private companion object {
        const val SETTLE_MILLIS = 1_500L
    }
}
