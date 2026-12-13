package com.dominikdomotor.nextcloudpasswords.ui

import android.widget.EditText
import com.dominikdomotor.nextcloudpasswords.data.PasswordUrls

/**
 * Puts `https://` into an empty address field when it is entered, and takes it out again if nothing was added.
 *
 * Only while the field can be edited: a read-only card must not grow text by being touched.
 */
fun EditText.offerWebPrefix() {
    setOnFocusChangeListener { _, focused ->
        val current = text?.toString().orEmpty()
        when {
            focused && isEnabled && current.isEmpty() -> {
                setText(PasswordUrls.WEB_PREFIX)
                setSelection(length())
            }
            !focused && current == PasswordUrls.WEB_PREFIX -> setText("")
        }
    }
}
