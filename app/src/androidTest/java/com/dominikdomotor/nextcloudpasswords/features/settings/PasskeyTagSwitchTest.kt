package com.dominikdomotor.nextcloudpasswords.features.settings

import android.view.View
import androidx.appcompat.widget.SwitchCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import com.dominikdomotor.nextcloudpasswords.features.syncUntil
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.dominikdomotor.nextcloudpasswords.passkeys.Passkey
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The switch that keeps the tag "Passkey" on entries with a passkey: off takes the tag away everywhere, on puts
 * it back, and either asks first.
 *
 * The entry gets its passkey the way another client would leave one: as a custom field, written on the server.
 * The key in it is not a key; nothing here signs in with it.
 */
@RunWith(AndroidJUnit4::class)
class PasskeyTagSwitchTest {
    @Test
    fun theSwitchAsksThenRemovesTheTagEverywhereAndPutsItBack() =
        FeatureRun.on("passkey-tag-switch") {
            val api = PasswordsApiClient(storage)
            val label = "uitest-passkeytag-${System.currentTimeMillis()}"
            val wasOn = storage.settings.value.tagPasskeys
            try {
                step("An entry that gets a passkey gets the tag") {
                    storage.updateSettings { it.tagPasskeys = true }
                    val created = createPassword(label, "passkey.user", SECRET)
                    val fields =
                        PasskeyFields.write(
                            created.customFields,
                            Passkey(id = "uitest", rpId = "uitest.example", userName = "passkey.user", privateKey = "not-a-key"),
                        )
                    val changed = runBlocking {
                        api.call(
                            "password/update",
                            "PATCH",
                            mapOf(
                                "id" to created.id,
                                "password" to created.password,
                                "label" to created.label,
                                "username" to created.username,
                                "hash" to created.hash,
                                "customFields" to fields,
                            ),
                        )
                    }
                    assertNull("The passkey could not be put on the entry.", changed.failureOrNull())
                    syncUntil { tagged(label) }
                }

                step("Switching it off asks first, and cancelling leaves everything as it was") {
                    app.switchTab(R.id.navigation_settings, R.id.openAutofillOptionsSetting)
                    app.scrollIntoView(R.id.tagPasskeysSettingSwitch)
                    pressRow()
                    val remove = app.string(R.string.tag_passkeys_off_confirm)
                    assertTrue("Switching the tag off did not ask.", app.waitUntil { app.shownButton(remove) })
                    app.clickButton(app.string(R.string.cancel))
                    assertTrue("The question stayed up.", app.waitUntil { !app.shownButton(remove) })
                    assertTrue("Cancelling switched it off all the same.", storage.settings.value.tagPasskeys && switchIsOn())
                    assertTrue("Cancelling took the tag off.", tagged(label))
                }

                step("Confirmed, the tag comes off the entry and is gone from the account") {
                    pressRow()
                    app.clickButton(app.string(R.string.tag_passkeys_off_confirm))
                    assertTrue(
                        "The tag is still on the entry, or still on the account.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) {
                            PasskeyTag.find(storage.tags.value) == null && stored(label)?.tags?.isEmpty() == true
                        },
                    )
                    assertTrue("The server still lists the tag.", app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { !onServer(api) })
                    assertTrue("The switch does not show that it is off.", !storage.settings.value.tagPasskeys && !switchIsOn())
                }

                step("Switched on again, after asking, the tag is back on the entry") {
                    pressRow()
                    val add = app.string(R.string.tag_passkeys_on_confirm)
                    assertTrue("Switching the tag on did not ask.", app.waitUntil { app.shownButton(add) })
                    app.clickButton(add)
                    assertTrue(
                        "The entry never got its tag back.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { tagged(label) },
                    )
                    assertTrue("The server does not list the tag.", onServer(api))
                }

                step("Delete the entry") {
                    app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                    openEntry(label)
                    deleteOpenEntry(label)
                }
            } finally {
                storage.updateSettings { it.tagPasskeys = wasOn }
            }
        }

    private fun FeatureRun.stored(label: String) = storage.passwords.value.firstOrNull { it.label == label }

    private fun FeatureRun.tagged(label: String): Boolean {
        val tag = PasskeyTag.find(storage.tags.value)?.id ?: return false
        return stored(label)?.tags?.contains(tag) == true
    }

    private fun FeatureRun.switchIsOn(): Boolean {
        var on = false
        app.act(R.id.tagPasskeysSettingSwitch) { on = (it as SwitchCompat).isChecked }
        return on
    }

    private fun FeatureRun.pressRow() = app.act(R.id.tagPasskeysSettingSwitch) { (it.parent as View).performClick() }

    /** Whether the server lists a tag called Passkey that is not in its trash. */
    private fun onServer(api: PasswordsApiClient): Boolean = runBlocking {
        var listed = false
        api.request("tag/list", "POST", emptyMap<String, String>()) { body ->
            listed =
                com.google.gson.JsonParser.parseString(body).asJsonArray.any {
                    val tag = it.asJsonObject
                    tag.get("label").asString == PasskeyTag.LABEL && tag.get("trashed")?.asBoolean != true
                }
        }
        listed
    }

    private companion object {
        const val SECRET = "Ui-Test-Secret-1"
    }
}
