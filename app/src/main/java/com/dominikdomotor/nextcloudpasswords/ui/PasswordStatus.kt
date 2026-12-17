package com.dominikdomotor.nextcloudpasswords.ui

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore

/**
 * The server's password security rating.
 *
 * The colour and explanation used to be re-derived in four places from hardcoded `Color.GREEN` / `YELLOW` / `RED`
 * values, which were unreadable against the light theme.
 */
enum class PasswordStatus(@param:ColorRes val colorResId: Int, @param:StringRes val explanationResId: Int) {
    SECURE(R.color.password_status_secure, R.string.the_password_is_secure),
    WEAKENED(R.color.password_status_warning, R.string.the_password_is_either_outdated_or_a_duplicate),
    INSECURE(R.color.password_status_insecure, R.string.the_password_is_insecure),
    UNKNOWN(R.color.password_status_warning, R.string.the_security_status_of_the_password_was_not_checked),

    /** Created on this device and not uploaded yet, so the server has had nothing to rate. */
    PENDING(R.color.password_status_pending, R.string.password_waiting_for_upload);

    companion object {
        /**
         * Why the server rated a password the way it did, where it said.
         *
         * The rating alone leaves "weakened" meaning either of two things that call for different remedies, and the
         * server sends which one in [statusCode]. An unknown code falls back to what the rating says.
         */
        @StringRes
        fun explanationFor(status: Int, statusCode: String): Int =
            when (statusCode) {
                "DUPLICATE" -> R.string.password_status_duplicate
                "OUTDATED" -> R.string.password_status_outdated
                "BREACHED" -> R.string.password_status_breached
                else -> from(status).explanationResId
            }

        fun from(status: Int): PasswordStatus =
            when (status) {
                0 -> SECURE
                1 -> WEAKENED
                2 -> INSECURE
                PendingPasswordStore.PENDING_STATUS -> PENDING
                else -> UNKNOWN
            }
    }
}
