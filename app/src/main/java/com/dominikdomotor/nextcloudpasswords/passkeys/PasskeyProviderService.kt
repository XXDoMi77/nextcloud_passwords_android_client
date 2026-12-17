package com.dominikdomotor.nextcloudpasswords.passkeys

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Answers the system's credential picker: "could you save a passkey here?" and "which passkeys have you for this
 * site?".
 *
 * Nothing secret leaves from here. Each answer is a row for the picker with a screen behind it, and only that
 * screen, after asking who is holding the phone, makes or uses a key.
 */
@AndroidEntryPoint
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyProviderService : CredentialProviderService() {
    @Inject lateinit var store: PasskeyStore
    @Inject lateinit var storageManager: StorageManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>,
    ) {
        if (request !is BeginCreatePublicKeyCredentialRequest) {
            return callback.onError(CreateCredentialUnknownException("Only passkeys are kept here."))
        }
        val entry =
            CreateEntry.Builder(getString(R.string.app_name), screen(PasskeyCreateActivity::class.java, null)).build()
        callback.onResult(BeginCreateCredentialResponse.Builder().addCreateEntry(entry).build())
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>,
    ) {
        scope.launch {
            // Asked by the system, possibly in a process that has read nothing yet: the passkeys are on the
            // password entries, and those have to be loaded before any can be offered.
            storageManager.load()
            callback.onResult(BeginGetCredentialResponse.Builder().setCredentialEntries(entriesFor(request)).build())
        }
    }

    private fun entriesFor(request: BeginGetCredentialRequest) =
            request.beginGetCredentialOptions.filterIsInstance<BeginGetPublicKeyCredentialOption>().flatMap { option ->
                val options = WebAuthn.parseRequest(option.requestJson) ?: return@flatMap emptyList()
                store.matching(options).map { passkey ->
                    PublicKeyCredentialEntry.Builder(
                            this,
                            passkey.userName.ifEmpty { passkey.rpId },
                            screen(PasskeyGetActivity::class.java, passkey.id),
                            option,
                        )
                        .setDisplayName(passkey.userDisplayName.ifEmpty { null })
                        .build()
                }
            }

    /** Signing out of a site leaves its passkey where it is; there is no session here to forget. */
    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>,
    ) = callback.onResult(null)

    /**
     * The screen behind a row of the picker.
     *
     * Mutable, because the system adds the request to it when the row is tapped. The action differs per passkey so
     * two rows of one answer are two pending intents, not one overwritten by the other.
     */
    private fun screen(activity: Class<*>, passkeyId: String?): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, activity).setAction("$ACTION_PREFIX${passkeyId.orEmpty()}").putExtra(EXTRA_PASSKEY_ID, passkeyId),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val EXTRA_PASSKEY_ID = "passkey_id"
        private const val ACTION_PREFIX = "com.dominikdomotor.nextcloudpasswords.PASSKEY."
    }
}
