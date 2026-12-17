package com.dominikdomotor.nextcloudpasswords.ui

import androidx.annotation.StringRes
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView

/** The name a view goes by, on its chip and in the settings. */
@get:StringRes
val PasswordView.label: Int
    get() =
        when (this) {
            PasswordView.ALL -> R.string.password_view_all
            PasswordView.FAVORITES -> R.string.password_view_favorites
            PasswordView.SHARED_WITH_ME -> R.string.password_view_shared_with_me
            PasswordView.SHARED_BY_ME -> R.string.password_view_shared_by_me
            PasswordView.WEAK -> R.string.password_view_weak
            PasswordView.TAGS -> R.string.password_view_tags
            PasswordView.PASSKEYS -> R.string.passkeys
            PasswordView.TRASH -> R.string.password_view_trash
        }
