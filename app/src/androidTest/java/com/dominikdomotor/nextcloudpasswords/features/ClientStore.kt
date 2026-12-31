package com.dominikdomotor.nextcloudpasswords.features

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.view.children
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.capture.AppDriver
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.dominikdomotor.nextcloudpasswords.ui.PullToRefreshLayout
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/**
 * The server's store of client settings, asked directly: what another installation of the app would read and
 * write there. A test that only looked at what this app stored would be checking the app against itself.
 */
object ClientStore {
    /** Everything the account's client settings hold, by name. */
    fun list(api: PasswordsApiClient): Map<String, String?> = runBlocking {
        var listed = emptyMap<String, String?>()
        val result =
            api.request("settings/list", "POST", mapOf("scopes" to listOf("client"))) { body ->
                val parsed = JsonParser.parseString(body)
                if (parsed.isJsonObject) {
                    listed =
                        parsed.asJsonObject.entrySet().associate { (name, value) ->
                            name to value.takeIf { it.isJsonPrimitive }?.asString
                        }
                }
            }
        assertNull("The server's client settings could not be read.", result.failureOrNull())
        listed
    }

    /** Stores [values] the way another installation would. */
    fun set(api: PasswordsApiClient, values: Map<String, String>) = runBlocking {
        assertNull("The server did not take the client settings.", api.call("settings/set", "POST", values).failureOrNull())
    }
}

/** Pulls to refresh on the password list until [done], a few times over: one sync can be a moment too early. */
fun FeatureRun.syncUntil(done: () -> Boolean) {
    var finished = false
    repeat(SYNC_ATTEMPTS) {
        if (finished) return@repeat
        app.act(R.id.passwords_pull_refresh) { (it as PullToRefreshLayout).onRefresh?.invoke() }
        finished = app.waitUntil(SYNC_MILLIS) { done() }
    }
    assertTrue("The sync never brought what was expected.", finished)
}

/** Presses the button labelled [text] in the window [anchor] is in: two dialogs can each have a Save. */
fun pressButtonBeside(anchor: View, text: String) =
    AppDriver.onMain {
        val button = buttonsIn(anchor.rootView).firstOrNull { it.isShown && it.text.toString() == text }
        checkNotNull(button) { "that window has no button labelled '$text'" }.performClick()
    }

/** Everything the window of [root] says, for a message put together from several parts. */
fun textIn(root: View): String {
    var text = ""
    AppDriver.onMain { text = textViewsIn(root).filter { it.isShown }.joinToString("\n") { it.text.toString() } }
    return text
}

private fun buttonsIn(view: View): List<Button> =
    when (view) {
        is Button -> listOf(view)
        is ViewGroup -> view.children.flatMap(::buttonsIn).toList()
        else -> emptyList()
    }

private fun textViewsIn(view: View): List<TextView> =
    when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> view.children.flatMap(::textViewsIn).toList()
        else -> emptyList()
    }

private const val SYNC_ATTEMPTS = 3
private const val SYNC_MILLIS = 15_000L
