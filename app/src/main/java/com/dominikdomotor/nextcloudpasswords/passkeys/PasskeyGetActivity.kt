package com.dominikdomotor.nextcloudpasswords.passkeys

import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.PendingIntentHandler
import com.dominikdomotor.nextcloudpasswords.R
import dagger.hilt.android.AndroidEntryPoint

/** Signs a site's challenge with the passkey that was picked. */
@AndroidEntryPoint
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyGetActivity : PasskeyActivity() {
    override fun handle() {
        val request = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) ?: return refuse()
        val asked =
            request.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().firstOrNull() ?: return refuse()
        val caller =
            PasskeyCaller.of(this, request.callingAppInfo)
                ?: return refuse("Passkeys are only used on websites opened in a known browser so far.")
        val options = WebAuthn.parseRequest(asked.requestJson, caller.host) ?: return refuse("The request is unreadable.")
        val passkey =
            store.find(intent.getStringExtra(PasskeyProviderService.EXTRA_PASSKEY_ID).orEmpty())
                ?: return refuse("The passkey is no longer here.")
        // The row was offered for this site, but the request that comes with the tap is the one that counts.
        if (passkey.rpId != options.rpId || !caller.mayUse(options.rpId)) {
            return refuse("The page may not use the passkey of ${passkey.rpId}.")
        }
        if (options.allowed.isNotEmpty() && passkey.id !in options.allowed) return refuse("The site did not ask for this passkey.")

        val reason = getString(R.string.passkey_verify_use, options.rpId)
        verifyUser(options.userVerification == WebAuthn.REQUIRED, reason) { verified ->
            val authenticatorData = WebAuthn.authenticatorData(options.rpId, verified)
            val browsersHash = asked.clientDataHash
            val clientData =
                if (browsersHash != null) CLIENT_DATA_KEPT_BY_BROWSER
                else WebAuthn.clientData(WebAuthn.GET, options.challenge, caller.origin, null)
            val signature =
                WebAuthn.sign(
                    WebAuthn.decode(passkey.privateKey),
                    authenticatorData,
                    browsersHash ?: WebAuthn.sha256(clientData),
                )
            val answer = Intent()
            PendingIntentHandler.setGetCredentialResponse(
                answer,
                GetCredentialResponse(
                    PublicKeyCredential(
                        WebAuthn.assertionResponse(passkey.id, passkey.userHandle, authenticatorData, clientData, signature)
                    )
                ),
            )
            setResult(RESULT_OK, answer)
            finish()
            store.markUsed(passkey)
        }
    }

    override fun refuse(reason: String?) {
        val answer = Intent()
        PendingIntentHandler.setGetCredentialException(
            answer,
            if (reason == null) GetCredentialCancellationException() else GetCredentialUnknownException(reason),
        )
        setResult(RESULT_OK, answer)
        finish()
    }
}
