package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.provider.PendingIntentHandler
import androidx.lifecycle.lifecycleScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.ui.EntryChooser
import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import javax.inject.Inject
import kotlinx.coroutines.launch
import dagger.hilt.android.AndroidEntryPoint

/** Makes a passkey for the site that asked, once "save in Nextcloud Passwords" was picked. */
@AndroidEntryPoint
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCreateActivity : PasskeyActivity() {
    @Inject lateinit var faviconStore: FaviconStore

    override fun handle() {
        val request = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) ?: return refuse()
        val asked = request.callingRequest as? CreatePublicKeyCredentialRequest ?: return refuse()
        val caller =
            PasskeyCaller.of(this, request.callingAppInfo)
                ?: return refuse("Passkeys are only made for websites opened in a known browser so far.")
        val options = WebAuthn.parseCreation(asked.requestJson, caller.host) ?: return refuse("The request is unreadable.")
        if (!caller.mayUse(options.rpId)) return refuse("The page may not make passkeys for ${options.rpId}.")
        if (WebAuthn.ES256 !in options.algorithms) return refuse("The site accepts none of the key types kept here.")
        if (store.all().any { it.id in options.excluded }) return refuse("This account already has a passkey here.")
        if (!store.signedIn) return refuse("Sign in to Nextcloud Passwords first; passkeys are kept with its passwords.")

        val reason = getString(R.string.passkey_verify_create, options.rpId)
        verifyUser(options.userVerification == WebAuthn.REQUIRED, reason) { verified ->
            val credential = WebAuthn.newCredential()
            val authenticatorData = WebAuthn.authenticatorData(options.rpId, verified, credential)
            val clientData =
                if (asked.clientDataHash != null) CLIENT_DATA_KEPT_BY_BROWSER
                else WebAuthn.clientData(WebAuthn.CREATE, options.challenge, caller.origin, null)
            val passkey =
                Passkey(
                    id = WebAuthn.encode(credential.id),
                    rpId = options.rpId,
                    rpName = options.rpName,
                    userHandle = options.userHandle,
                    userName = options.userName,
                    userDisplayName = options.userDisplayName,
                    privateKey = WebAuthn.encode(credential.keys.private.encoded),
                    created = System.currentTimeMillis(),
                )
            chooseEntry(passkey, options.excluded) { entry ->
              lifecycleScope.launch {
                // Kept before the site hears of it: a passkey the site knows and nobody holds is the worse half.
                // So a passkey that could not be kept is one the site is never told about. Kept on this device,
                // that is, which takes no time; the site is not made to wait for the server as well.
                val kept =
                    store.keep(passkey, entry)
                        ?: return@launch refuse("The passkey could not be saved with your passwords.")
                val answer = Intent()
                PendingIntentHandler.setCreateCredentialResponse(
                    answer,
                    CreatePublicKeyCredentialResponse(
                        WebAuthn.registrationResponse(credential, authenticatorData, clientData)
                    ),
                )
                setResult(RESULT_OK, answer)
                // Said by a screen of its own, which stays while this one goes: the site gets its answer when this
                // closes, and the page says nothing of where the passkey went.
                val replaced = entry != null && PasskeyFields.read(entry.customFields) != null
                startActivity(PasskeySavedActivity.intent(this@PasskeyCreateActivity, kept, passkey.rpId, replaced))
                finish()
                store.uploadSoon()
              }
            }
        }
    }

    /**
     * Asks which entry the passkey goes on, where there is a choice.
     *
     * A site with entries already may have several accounts, and the name the site gives the account need not be
     * the user name an entry was saved under. An entry that does not look like the site's can still be searched
     * for, and a new entry is always the last choice.
     */
    private fun chooseEntry(passkey: Passkey, known: List<String>, then: (Password?) -> Unit) {
        // An entry with a passkey for this account that the site never took in comes first: choosing it replaces
        // that passkey, rather than leaving a second, dead one beside the new one.
        val stale = store.replaceable(passkey, known)
        val suggested = stale.firstOrNull() ?: store.suggestedEntry(passkey)
        val candidates = (stale + store.candidates(passkey)).sortedByDescending { it.id == suggested?.id }
        val others = store.attachable() - candidates.toSet()
        if (candidates.isEmpty() && others.isEmpty()) return then(null)
        val account = passkey.userName.ifEmpty { passkey.userDisplayName }
        EntryChooser.show(
            this,
            FaviconBinder(faviconStore, lifecycleScope),
            R.string.passkey_entry_title,
            if (stale.isEmpty()) getString(R.string.passkey_entry_message, passkey.rpId, account)
            else getString(R.string.passkey_entry_message_stale, passkey.rpId, account, stale.first().label),
            candidates,
            others,
            onCancelled = { refuse() },
            onChosen = then,
        )
    }

    override fun refuse(reason: String?) {
        val answer = Intent()
        PendingIntentHandler.setCreateCredentialException(
            answer,
            if (reason == null) CreateCredentialCancellationException() else CreateCredentialUnknownException(reason),
        )
        setResult(RESULT_OK, answer)
        finish()
    }
}
