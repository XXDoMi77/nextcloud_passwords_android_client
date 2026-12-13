package com.dominikdomotor.nextcloudpasswords.activities

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.dominikdomotor.nextcloudpasswords.ui.Donation

/**
 * Where the browser comes back to after the donation page. It shows nothing itself: it brings the app forward and, for
 * a completed donation, asks it to say thank you. A cancelled one just returns to the app.
 */
class DonateReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forward =
            Intent(this, OverviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Donation.outcomeOf(intent?.data) == Donation.Outcome.THANKS) {
            forward.putExtra(Donation.EXTRA_THANKS, true)
        }
        startActivity(forward)
        finish()
    }
}
