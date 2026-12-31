package com.dominikdomotor.nextcloudpasswords.features.settings

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.SettingsSync
import com.dominikdomotor.nextcloudpasswords.features.ClientStore
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.syncUntil
import com.dominikdomotor.nextcloudpasswords.features.textIn
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.google.gson.JsonObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The settings kept on the server for the account's other devices.
 *
 * The other device is played by the test: it reads and writes the server's store directly. What this app did is
 * checked there, and what it should pick up is put there.
 */
@RunWith(AndroidJUnit4::class)
class SharedSettingsTest {
    @Test
    fun settingsGoToTheServerComeBackAndAreAskedAboutWhenBothSidesHaveSome() =
        FeatureRun.on("shared-settings") {
            val api = PasswordsApiClient(storage)
            val before = storage.settings.value
            val lengthBefore = before.passwordLength
            val countsBefore = before.showCounts
            val fromServer = app.string(R.string.settings_choice_server)
            val elsewhere = lengthBefore + ELSEWHERE
            val here = lengthBefore + HERE
            try {
                step("After a sync the server holds this device's settings") {
                    if (!storage.settings.value.syncSettings) {
                        storage.updateSettings {
                            it.syncSettings = true
                            it.settingsSyncBase = ""
                        }
                    }
                    syncUntil {
                        // Left over from a run that died half way: this device's settings are the ones to go by.
                        val device = app.string(R.string.settings_choice_device)
                        if (app.shownButton(device)) app.clickButton(device)
                        stored(api)?.get("passwordLength")?.asInt == lengthBefore &&
                            storage.settings.value.settingsSyncBase.isNotEmpty()
                    }
                }

                step("A switch flipped here reaches the server by itself, and so does flipping it back") {
                    app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
                    app.scrollIntoView(R.id.showCountsSettingSwitch)
                    listOf(!countsBefore, countsBefore).forEach { wanted ->
                        app.act(R.id.showCountsSettingSwitch) { (it.parent as View).performClick() }
                        assertTrue(
                            "The server never had the counts switch at $wanted.",
                            app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) {
                                stored(api)?.get("showCounts")?.asBoolean == wanted
                            },
                        )
                    }
                    app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                }

                step("A setting changed on another device arrives with the next sync") {
                    put(api) { it.addProperty("passwordLength", elsewhere) }
                    syncUntil { storage.settings.value.passwordLength == elsewhere }
                }

                step("A device with settings of its own is asked, and shown both values") {
                    storage.updateSettings {
                        it.settingsSyncBase = ""
                        it.passwordLength = here
                    }
                    syncUntil { app.shownButton(fromServer) }
                    val question = textIn(checkNotNull(app.dialogRoot()) { "the question is not a dialog" })
                    assertTrue("The question does not name the setting:\n$question", app.string(R.string.password_length) in question)
                    assertTrue(
                        "The question does not show both values:\n$question",
                        app.string(R.string.settings_choice_here, here.toString()) in question &&
                            app.string(R.string.settings_choice_there, elsewhere.toString()) in question,
                    )
                    assertTrue("Nothing was to change before the answer.", storage.settings.value.passwordLength == here)
                }

                step("Choosing the server's settings puts them on this device") {
                    app.clickButton(fromServer)
                    assertTrue(
                        "The server's password length did not arrive.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { storage.settings.value.passwordLength == elsewhere },
                    )
                    assertTrue("The question stayed up.", app.waitUntil { !app.shownButton(fromServer) })
                }

                step("Putting the setting back here puts it back on the server") {
                    storage.updateSettings { it.passwordLength = lengthBefore }
                    syncUntil { stored(api)?.get("passwordLength")?.asInt == lengthBefore }
                }
            } finally {
                storage.updateSettings {
                    it.passwordLength = lengthBefore
                    it.showCounts = countsBefore
                }
            }
        }

    /** The settings the server holds, or null while it holds none that can be read. */
    private fun stored(api: PasswordsApiClient): JsonObject? =
        (SettingsSync.decode(ClientStore.list(api)) as? SettingsSync.Stored.Values)?.values

    private fun put(api: PasswordsApiClient, change: (JsonObject) -> Unit) {
        val values = checkNotNull(stored(api)) { "the server holds no settings to change" }.deepCopy()
        change(values)
        ClientStore.set(api, SettingsSync.encode(values))
    }

    private companion object {
        const val ELSEWHERE = 7
        const val HERE = 3
    }
}
