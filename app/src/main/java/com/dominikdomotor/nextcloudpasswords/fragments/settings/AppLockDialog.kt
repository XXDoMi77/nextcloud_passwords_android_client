package com.dominikdomotor.nextcloudpasswords.fragments.settings

import android.app.Activity
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.activities.LockActivity
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The two dialogs behind the "App lock" row: one sets a PIN or password, the other asks for the current one.
 *
 * Changing or removing the lock asks for the current secret even though the app is open at that point. An unlocked
 * phone left on a table would otherwise be enough to take the lock off.
 */
object AppLockDialog {
    /** Asks for a new secret, twice, and hands it over once both entries agree. */
    fun showSetUp(activity: Activity, initialKind: AppLockKind, onChosen: (secret: String, kind: AppLockKind) -> Unit) {
        val dialog = AppDialog(activity)
        val content = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_app_lock, null)
        val kindGroup = content.findViewById<MaterialButtonToggleGroup>(R.id.app_lock_kind)
        val newLayout = content.findViewById<TextInputLayout>(R.id.app_lock_new_layout)
        val repeatLayout = content.findViewById<TextInputLayout>(R.id.app_lock_repeat_layout)
        val newField = content.findViewById<EditText>(R.id.app_lock_new)
        val repeatField = content.findViewById<EditText>(R.id.app_lock_repeat)

        fun chosenKind() =
            if (kindGroup.checkedButtonId == R.id.app_lock_kind_password) AppLockKind.PASSWORD else AppLockKind.PIN

        fun applyKind() {
            val isPin = chosenKind() == AppLockKind.PIN
            newLayout.setHint(if (isPin) R.string.app_lock_new_pin else R.string.app_lock_new_password)
            repeatLayout.setHint(if (isPin) R.string.app_lock_repeat_pin else R.string.app_lock_repeat_password)
            for (field in listOf(newField, repeatField)) {
                // What was typed for the other kind is thrown away: letters have no business in a PIN.
                field.text?.clear()
                field.inputType = inputTypeFor(chosenKind())
            }
            newLayout.error = null
            repeatLayout.error = null
        }

        kindGroup.check(
            if (initialKind == AppLockKind.PASSWORD) R.id.app_lock_kind_password else R.id.app_lock_kind_pin
        )
        applyKind()
        kindGroup.addOnButtonCheckedListener { _, _, isChecked -> if (isChecked) applyKind() }

        fun save() {
            val kind = chosenKind()
            val secret = newField.text.toString()
            newLayout.error = null
            repeatLayout.error = null
            when {
                secret.length < AppLock.MIN_LENGTH ->
                    newLayout.error =
                        activity.getString(
                            if (kind == AppLockKind.PIN) R.string.app_lock_pin_too_short
                            else R.string.app_lock_password_too_short,
                            AppLock.MIN_LENGTH,
                        )
                secret != repeatField.text.toString() ->
                    repeatLayout.error = activity.getString(R.string.app_lock_mismatch)
                else -> {
                    dialog.dismiss()
                    onChosen(secret, kind)
                }
            }
        }
        // Said outright, because "next" on its own goes to the nearest thing that can take focus, and that is the
        // eye at the end of this field rather than the field below.
        newField.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_NEXT || LockActivity.isEnter(action, event)) repeatField.requestFocus()
            true
        }
        repeatField.setOnEditorActionListener { _, action, event ->
            if (LockActivity.isEnter(action, event)) save()
            true
        }

        dialog
            .title(R.string.app_lock_set_up)
            .scrollingContent(content)
            .button(R.string.cancel)
            .button(R.string.save, dismissOnClick = false) { save() }
            .showCompact()
        focusWithKeyboard(newField)
    }

    /**
     * Asks for the current secret, then turns the lock off or goes on to change it.
     *
     * Checked through [AppLock.unlock], so wrong guesses here count towards the same waiting time as on the lock
     * screen. Otherwise this dialog would be the place to guess without limit.
     */
    fun showCurrent(
        activity: Activity,
        scope: CoroutineScope,
        appLock: AppLock,
        onTurnOff: () -> Unit,
        onChange: () -> Unit,
    ) {
        val dialog = AppDialog(activity)
        val content = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_app_lock, null)
        val isPin = appLock.kind == AppLockKind.PIN
        for (id in listOf(R.id.app_lock_explanation, R.id.app_lock_kind, R.id.app_lock_new_layout, R.id.app_lock_repeat_layout)) {
            content.findViewById<View>(id).visibility = View.GONE
        }
        val currentLayout = content.findViewById<TextInputLayout>(R.id.app_lock_current_layout)
        val currentField = content.findViewById<EditText>(R.id.app_lock_current)
        currentLayout.visibility = View.VISIBLE
        currentLayout.setHint(if (isPin) R.string.app_lock_current_pin else R.string.app_lock_current_password)
        currentField.inputType = inputTypeFor(appLock.kind)

        var checking = false
        fun verifyThen(action: () -> Unit) {
            if (checking) return
            checking = true
            currentLayout.error = null
            scope.launch {
                val attempt = appLock.unlock(currentField.text.toString())
                checking = false
                if (!dialog.isShowing) return@launch
                when (attempt) {
                    AppLock.Attempt.Unlocked -> {
                        dialog.dismiss()
                        action()
                    }
                    AppLock.Attempt.Wrong ->
                        currentLayout.error =
                            activity.getString(
                                if (isPin) R.string.app_lock_wrong_pin else R.string.app_lock_wrong_password
                            )
                    is AppLock.Attempt.Wait -> {
                        val seconds = ((attempt.untilMillis - System.currentTimeMillis() + 999) / 1_000).toInt()
                        currentLayout.error =
                            activity.resources.getQuantityString(
                                R.plurals.app_lock_try_again_in,
                                seconds.coerceAtLeast(1),
                                seconds.coerceAtLeast(1),
                            )
                    }
                }
            }
        }

        dialog
            .title(R.string.app_lock)
            .scrollingContent(content)
            .button(R.string.cancel)
            .button(R.string.app_lock_turn_off, destructive = true, dismissOnClick = false) { verifyThen(onTurnOff) }
            .button(R.string.app_lock_change, dismissOnClick = false) { verifyThen(onChange) }
            .showCompact()
        focusWithKeyboard(currentField)
    }

    /** A dialog that is nothing but a field to type into should not need a tap before the keyboard comes up. */
    private fun focusWithKeyboard(field: EditText) {
        field.requestFocus()
        // Posted: the keyboard is only given to a window that has the focus, and the dialog has just been shown.
        field.post {
            field.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
        }
    }

    private fun inputTypeFor(kind: AppLockKind) =
        if (kind == AppLockKind.PIN) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
}
