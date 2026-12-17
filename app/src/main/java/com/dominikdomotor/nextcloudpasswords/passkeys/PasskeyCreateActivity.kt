package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.provider.PendingIntentHandler
import com.dominikdomotor.nextcloudpasswords.R
import dagger.hilt.android.AndroidEntryPoint

/** Makes a passkey for the site that asked, once "save in Nextcloud Passwords" was picked. */
@AndroidEntryPoint
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCreateActivity : PasskeyActivity() {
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

        val reason = getString(R.string.passkey_verify_create, options.rpId)
        verifyUser(options.userVerification == WebAuthn.REQUIRED, reason) { verified ->
            val credential = WebAuthn.newCredential()
            val authenticatorData = WebAuthn.authenticatorData(options.rpId, verified, credential)
            val clientData =
                if (asked.clientDataHash != null) CLIENT_DATA_KEPT_BY_BROWSER
                else WebAuthn.clientData(WebAuthn.CREATE, options.challenge, caller.origin, null)
            // Stored before the site hears of it: a passkey the site knows and the phone lost is the worse half.
            store.add(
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
            )
            val answer = Intent()
            PendingIntentHandler.setCreateCredentialResponse(
                answer,
                CreatePublicKeyCredentialResponse(
                    WebAuthn.registrationResponse(credential, authenticatorData, clientData)
                ),
            )
            setResult(RESULT_OK, answer)
            finish()
        }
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
