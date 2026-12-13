package com.dominikdomotor.nextcloudpasswords.features.settings

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.data.AppLock
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.ui.BiometricGate
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app lock from end to end: set a PIN, get locked out and back in, use a fingerprint, change to a password, and
 * take the lock off again.
 *
 * The app is sent to the background and brought back for real each time, so what locks it is what locks it for a
 * user. The one thing stood in for is the fingerprint sensor: an emulator has no finger enrolled, so a stand-in
 * answers where the system's prompt would, and everything the app does around the prompt is the real thing.
 *
 * Whatever happens, the lock is removed at the end. A lock left behind would shut every other test out.
 */
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    /** Stands in for the sensor: remembers that it was asked, and succeeds when the test says so. */
    private class FakeSensor : BiometricGate {
        @Volatile var pending: (() -> Unit)? = null

        override fun isAvailable(context: Context) = true

        override fun authenticate(activity: FragmentActivity, title: String, cancelLabel: String, onSuccess: () -> Unit) {
            pending = onSuccess
        }
    }

    @Test
    fun pinPasswordBiometricsAndRemoval() =
        FeatureRun.on("app-lock") {
            lateinit var appLock: AppLock
            app.scenario.onActivity { appLock = (it as com.dominikdomotor.nextcloudpasswords.activities.BaseActivity).appLock }
            val systemSensor = BiometricGate.current
            val sensor = FakeSensor()
            try {
                appLock.remove()
                step("Open the settings") { app.switchTab(R.id.navigation_settings, R.id.logoutSetting) }

                step("Biometrics cannot be switched on without a lock") {
                    app.click(R.id.appLockBiometricsSetting)
                    assertFalse("Biometrics were stored as on with no lock set.", storage.settings.value.appLockBiometrics)
                    assertFalse("The switch shows on with no lock set.", switchShows(R.id.appLockBiometricsSettingSwitch))
                }

                step("A PIN that is too short is refused") {
                    app.click(R.id.appLockSetting)
                    assertTrue("The set-up dialog did not open.", app.waitUntil { field(R.id.app_lock_new) != null })
                    assertEquals("A new lock does not start as a PIN on the number pad.", InputType.TYPE_CLASS_NUMBER, field(R.id.app_lock_new)!!.inputType and InputType.TYPE_MASK_CLASS)
                    typeInto(R.id.app_lock_new, "12")
                    typeInto(R.id.app_lock_repeat, "12")
                    app.clickButton(app.string(R.string.save))
                    assertTrue("No error for a PIN of two digits.", app.waitUntil { errorOf(R.id.app_lock_new_layout) != null })
                    assertEquals("A PIN of two digits was stored.", AppLockKind.NONE, storage.settings.value.appLockKind)
                }

                step("Two different entries are refused") {
                    typeInto(R.id.app_lock_new, PIN)
                    typeInto(R.id.app_lock_repeat, "9999")
                    app.clickButton(app.string(R.string.save))
                    assertTrue("No error for two different entries.", app.waitUntil { errorOf(R.id.app_lock_repeat_layout) != null })
                    assertEquals("A PIN that was not repeated correctly was stored.", AppLockKind.NONE, storage.settings.value.appLockKind)
                }

                step("Set a PIN") {
                    typeInto(R.id.app_lock_repeat, PIN)
                    app.clickButton(app.string(R.string.save))
                    assertTrue("The PIN was not stored.", app.waitUntil { storage.settings.value.appLockKind == AppLockKind.PIN })
                    assertTrue("The dialog stayed open.", app.waitUntil { field(R.id.app_lock_new) == null })
                    assertFalse("The PIN itself is in the settings.", PIN in storage.settings.value.appLockHash)
                    assertTrue("The row does not say the lock is on.", app.waitUntil { textOf(R.id.appLockSettingDescription) == app.string(R.string.app_lock_description_pin) })
                    assertFalse("Setting the PIN locked the app straight away.", appLock.isLocked)
                }

                step("Leaving the app locks it") {
                    leaveAndReturn(appLock)
                    assertTrue("No lock screen after coming back.", app.waitUntil { field(R.id.lockSecret) != null })
                    assertEquals("The PIN field does not bring up the number pad.", InputType.TYPE_CLASS_NUMBER, field(R.id.lockSecret)!!.inputType and InputType.TYPE_MASK_CLASS)
                    assertFalse("The screen behind the lock is still drawn.", app.shown(R.id.logoutSetting))
                }

                step("A wrong PIN and Enter stays locked") {
                    typeInto(R.id.lockSecret, "0000")
                    pressEnter(R.id.lockSecret)
                    assertTrue("No error for a wrong PIN.", app.waitUntil { errorOf(R.id.lockSecretLayout) == app.string(R.string.app_lock_wrong_pin) })
                    assertTrue("A wrong PIN opened the app.", appLock.isLocked)
                    assertEquals("The wrong attempt was not counted.", 1, storage.settings.value.appLockFailedAttempts)
                }

                step("The right PIN and Enter opens the app") {
                    typeInto(R.id.lockSecret, PIN)
                    pressEnter(R.id.lockSecret)
                    assertTrue("The lock screen stayed.", app.waitUntil { field(R.id.lockSecret) == null })
                    assertFalse("The session is still locked.", appLock.isLocked)
                    assertTrue("The settings did not come back.", app.waitUntil { app.shown(R.id.logoutSetting) })
                    assertEquals("The count of wrong attempts was not reset.", 0, storage.settings.value.appLockFailedAttempts)
                }

                step("Switch biometrics on") {
                    BiometricGate.current = sensor
                    app.click(R.id.appLockBiometricsSetting)
                    assertTrue("Biometrics were not stored as on.", app.waitUntil { storage.settings.value.appLockBiometrics })
                    assertTrue("The switch does not show on.", app.waitUntil { switchShows(R.id.appLockBiometricsSettingSwitch) })
                }

                step("The lock screen asks for a fingerprint and opens on it") {
                    leaveAndReturn(appLock)
                    assertTrue("No lock screen after coming back.", app.waitUntil { field(R.id.lockSecret) != null })
                    assertTrue("The fingerprint was not asked for.", app.waitUntil { sensor.pending != null })
                    assertNotNull("No fingerprint button on the lock screen.", app.findOnAnyWindow(R.id.lockBiometrics))
                    AppDriver.onMain { sensor.pending!!.invoke() }
                    sensor.pending = null
                    assertTrue("The fingerprint did not open the app.", app.waitUntil { field(R.id.lockSecret) == null && !appLock.isLocked })
                }

                step("Switch biometrics off") {
                    app.waitUntil { app.shown(R.id.appLockBiometricsSetting) }
                    app.click(R.id.appLockBiometricsSetting)
                    assertTrue("Biometrics were not stored as off.", app.waitUntil { !storage.settings.value.appLockBiometrics })
                    leaveAndReturn(appLock)
                    assertTrue("No lock screen after coming back.", app.waitUntil { field(R.id.lockSecret) != null })
                    assertNull("The fingerprint button is offered with biometrics off.", app.findOnAnyWindow(R.id.lockBiometrics))
                    assertNull("The fingerprint was asked for with biometrics off.", sensor.pending)
                    typeInto(R.id.lockSecret, PIN)
                    pressEnter(R.id.lockSecret)
                    assertTrue("The PIN did not open the app.", app.waitUntil { field(R.id.lockSecret) == null })
                }

                step("Changing the lock asks for the current PIN") {
                    app.waitUntil { app.shown(R.id.appLockSetting) }
                    app.click(R.id.appLockSetting)
                    assertTrue("The current PIN was not asked for.", app.waitUntil { field(R.id.app_lock_current) != null })
                    typeInto(R.id.app_lock_current, "0000")
                    app.clickButton(app.string(R.string.app_lock_change))
                    assertTrue("No error for a wrong current PIN.", app.waitUntil { errorOf(R.id.app_lock_current_layout) != null })
                    assertNull("A wrong current PIN led on to the set-up dialog.", field(R.id.app_lock_new))
                }

                step("Change to a password with letters") {
                    typeInto(R.id.app_lock_current, PIN)
                    app.clickButton(app.string(R.string.app_lock_change))
                    assertTrue("The set-up dialog did not open.", app.waitUntil { field(R.id.app_lock_new) != null })
                    app.clickOnAnyWindow(R.id.app_lock_kind_password)
                    assertTrue("Choosing a password did not change the field to text.", app.waitUntil { field(R.id.app_lock_new)!!.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT })
                    typeInto(R.id.app_lock_new, PASSWORD)
                    typeInto(R.id.app_lock_repeat, PASSWORD)
                    pressEnter(R.id.app_lock_repeat)
                    assertTrue("The password was not stored.", app.waitUntil { storage.settings.value.appLockKind == AppLockKind.PASSWORD })
                    assertTrue("The row does not say the lock uses a password.", app.waitUntil { textOf(R.id.appLockSettingDescription) == app.string(R.string.app_lock_description_password) })
                }

                step("The lock screen takes the password, not the old PIN") {
                    leaveAndReturn(appLock)
                    assertTrue("No lock screen after coming back.", app.waitUntil { field(R.id.lockSecret) != null })
                    assertEquals("The password field does not bring up the full keyboard.", InputType.TYPE_CLASS_TEXT, field(R.id.lockSecret)!!.inputType and InputType.TYPE_MASK_CLASS)
                    typeInto(R.id.lockSecret, PIN)
                    pressEnter(R.id.lockSecret)
                    assertTrue("No error for the old PIN.", app.waitUntil { errorOf(R.id.lockSecretLayout) == app.string(R.string.app_lock_wrong_password) })
                    typeInto(R.id.lockSecret, PASSWORD)
                    pressEnter(R.id.lockSecret)
                    assertTrue("The password did not open the app.", app.waitUntil { field(R.id.lockSecret) == null && !appLock.isLocked })
                }

                step("Turn the lock off") {
                    app.waitUntil { app.shown(R.id.appLockSetting) }
                    app.click(R.id.appLockSetting)
                    assertTrue("The current password was not asked for.", app.waitUntil { field(R.id.app_lock_current) != null })
                    typeInto(R.id.app_lock_current, PASSWORD)
                    app.clickButton(app.string(R.string.app_lock_turn_off))
                    assertTrue("The lock was not removed.", app.waitUntil { storage.settings.value.appLockKind == AppLockKind.NONE })
                    assertEquals("The hash outlived the lock.", "", storage.settings.value.appLockHash)
                    assertTrue("The row does not say the lock is off.", app.waitUntil { textOf(R.id.appLockSettingDescription) == app.string(R.string.app_lock_description_off) })
                }

                step("Without a lock, leaving the app does not lock it") {
                    leaveAndReturn(appLock)
                    assertTrue("The settings did not come back.", app.waitUntil { app.shown(R.id.logoutSetting) })
                    assertNull("A lock screen appeared with the lock off.", field(R.id.lockSecret))
                }
            } finally {
                BiometricGate.current = systemSensor
                appLock.remove()
            }
        }

    /**
     * Sends the app to the background and brings it back, the way pressing home and returning does.
     *
     * The wait in between is for the app to notice it has left the foreground, which it does a moment after its last
     * screen stops rather than at once, so that turning the device does not count as leaving.
     */
    private fun FeatureRun.leaveAndReturn(appLock: AppLock) {
        app.scenario.moveToState(Lifecycle.State.CREATED)
        if (appLock.isEnabled) {
            assertTrue("Leaving the app did not lock it.", app.waitUntil(BACKGROUND_WAIT_MILLIS) { appLock.isLocked })
        } else {
            Thread.sleep(BACKGROUND_SETTLE_MILLIS)
        }
        app.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun FeatureRun.field(id: Int): EditText? = app.findOnAnyWindow(id) as? EditText

    private fun FeatureRun.typeInto(id: Int, text: String) =
        app.type(checkNotNull(field(id)) { "the field is not on screen" }, text)

    /** The Enter key of the keyboard, which reaches a field as its editor action. */
    private fun FeatureRun.pressEnter(id: Int) {
        val target = checkNotNull(field(id)) { "the field is not on screen" }
        AppDriver.onMain { target.onEditorAction(EditorInfo.IME_ACTION_DONE) }
    }

    private fun FeatureRun.errorOf(layoutId: Int): String? {
        var error: String? = null
        val layout = app.findOnAnyWindow(layoutId) as? TextInputLayout ?: return null
        AppDriver.onMain { error = layout.error?.toString() }
        return error
    }

    private fun FeatureRun.textOf(id: Int): String {
        var text = ""
        app.act(id) { text = (it as TextView).text.toString() }
        return text
    }

    private fun FeatureRun.switchShows(id: Int): Boolean {
        var checked = false
        app.act(id) { checked = (it as SwitchCompat).isChecked }
        return checked
    }

    private companion object {
        const val PIN = "2580"
        const val PASSWORD = "Tr0ub4dor-x"
        const val BACKGROUND_WAIT_MILLIS = 5_000L
        const val BACKGROUND_SETTLE_MILLIS = 1_500L
    }
}
