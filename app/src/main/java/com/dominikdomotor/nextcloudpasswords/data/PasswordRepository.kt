package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyTag
import com.dominikdomotor.nextcloudpasswords.managers.PasswordGenerator
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.dominikdomotor.nextcloudpasswords.passkeys.Passkey
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.dataclasses.shares.SharesItem
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.dominikdomotor.nextcloudpasswords.managers.CseCryptoManager
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionManager
import com.dominikdomotor.nextcloudpasswords.managers.E2eSessionResult
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.managers.network.FaviconDownloader
import com.dominikdomotor.nextcloudpasswords.managers.network.PasswordsApiClient
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The single entry point the UI uses for password data.
 *
 * It owns the "talk to the server, then update the local store" sequencing that used to be spread across
 * `NetworkManager`, and reports every outcome as an [ApiResult] rather than a callback that fired the same way on
 * success and failure.
 */
@Singleton
class PasswordRepository
@Inject
constructor(
    private val api: PasswordsApiClient,
    private val storageManager: StorageManager,
    private val faviconStore: FaviconStore,
    private val faviconDownloader: FaviconDownloader,
    private val e2eSessionManager: E2eSessionManager,
    private val pendingPasswords: PendingPasswordStore,
    private val pendingPasskeys: PendingPasskeyStore,
    private val autofillLinkStore: AutofillLinkStore,
) {
    val passwords: StateFlow<List<Password>> = storageManager.passwords
    val folders: StateFlow<List<Folder>> = storageManager.folders
    val shares: StateFlow<List<SharesItem>> = storageManager.shares
    val tags: StateFlow<List<Tag>> = storageManager.tags
    val trash: StateFlow<List<Password>> = storageManager.trash
    val settings: StateFlow<Settings> = storageManager.settings
    val passphraseRequired = e2eSessionManager.passphraseRequired

    private val syncMutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)

    /** True while a refresh is in flight, wherever it was triggered from. */
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _showsSyncProgress = MutableStateFlow(false)

    /**
     * True while a sync the user should be able to see is running.
     *
     * Lives here rather than in a view model so the indicator survives a tab switch: pulling on the password list and
     * moving to the folder browser keeps showing progress in both.
     *
     * Not every sync sets it. Returning to the app from the background refreshes silently, because that happens on
     * every single switch back and a bar appearing each time is noise nobody asked for. A pull, an unlock and the one
     * sync that runs at start-up do set it - at start-up especially, since on a first run there is no cached data yet,
     * so without it the app is an empty screen that gives no sign of doing anything.
     */
    val isSyncVisible: StateFlow<Boolean> = _showsSyncProgress.asStateFlow()

    /**
     * Loads the encrypted data document. Idempotent; safe to call from every screen's start-up.
     *
     * Favicons are deliberately not part of this: decoding a few hundred cached PNGs took long enough to be visible as
     * a startup delay while the splash screen waited on it.
     */
    suspend fun load() = storageManager.load()

    /** One-off upgrade of the old single-blob favicon cache. Cheap when there is nothing to do. */
    suspend fun migrateFaviconCache() = faviconStore.migrateLegacyCache()

    /** Progressively decodes cached favicons, [orderedIds] first. See [FaviconStore.warmUp]. */
    suspend fun warmFavicons(orderedIds: List<String>) = faviconStore.warmUp(orderedIds)

    /**
     * Opens an API session if needed, then refreshes passwords, folders and shares.
     *
     * Serialised: the two list screens and the foreground refresh all call this, and running several at once would just
     * compete for the same endpoints.
     */
    suspend fun sync(showProgress: Boolean = false): ApiResult<Unit> {
        // Set before taking the lock: a pull that queues behind a background sync should still show
        // an indicator while it waits.
        if (showProgress) _showsSyncProgress.value = true
        try {
            return syncMutex.withLock {
                _isSyncing.value = true
                try {
                    // A session the server has let lapse, ten idle minutes on an encrypted account, is opened again
                    // by the next attempt; one retry spares the user a "session expired" for something routine.
                    val first = syncLocked()
                    if (first.failureOrNull()?.reason == FailureReason.SESSION_EXPIRED) syncLocked() else first
                } finally {
                    _isSyncing.value = false
                }
            }
        } finally {
            if (showProgress) _showsSyncProgress.value = false
        }
    }

    private suspend fun syncLocked(): ApiResult<Unit> {
        when (e2eSessionManager.ensureSession()) {
            E2eSessionResult.READY -> Unit
            E2eSessionResult.PASSPHRASE_REQUIRED -> return ApiResult.Failure(FailureReason.PASSPHRASE_REQUIRED)
            E2eSessionResult.INVALID_PASSPHRASE -> return ApiResult.Failure(FailureReason.PASSPHRASE_REQUIRED)
            E2eSessionResult.UNSUPPORTED_CHALLENGE -> return ApiResult.Failure(FailureReason.UNSUPPORTED_CHALLENGE)
            E2eSessionResult.FAILED -> return ApiResult.Failure(FailureReason.NETWORK)
        }

        // First of all: a setting changed on another device, the passkey tag for one, decides what the rest does.
        syncSettingsLocked()

        // Before the pull, so what was waiting comes back in the list the server sends.
        uploadPendingPasswords()

        // Also before the pull: a password someone has just shared with this account does not exist here until
        // the server's sharing job has run, and this is what makes it run now.
        api.runSharingJob()

        pullPasswords().onFailure {
            // The queue may have shrunk even though the list could not be refreshed.
            storageManager.refreshPendingPasswords()
            return it
        }

        // After the pull, unlike the queued passwords: each goes onto an entry, and whether that entry is still
        // there is only known from a fresh list.
        uploadPendingPasskeys()

        // Folders, shares and the server's theme are supporting data: report their failure but keep the
        // passwords we got.
        pullFolders()
        pullShares()
        pullTags()
        // After the tags, which say whether the account has the passkey tag yet and which entries carry it.
        if (settings.value.tagPasskeys) tagPasskeyEntries() else untagPasskeyEntries()
        pullTrash()
        pullServerTheme()
        syncRememberedChoices()
        return ApiResult.Success(Unit)
    }

    /**
     * Reads the colour the Nextcloud admin set in the Theming app.
     *
     * A different API to the rest of this class - the capabilities endpoint is core Nextcloud, not the Passwords app,
     * and it needs the OCS header - so it goes through [PasswordsApiClient.requestUrl] rather than `request`. The
     * colour is stored rather than applied directly, so the accent can be reset to it later without another call.
     */
    suspend fun pullServerTheme(): ApiResult<Unit> {
        val server = settings.value.server
        if (server.isBlank()) return ApiResult.Failure(FailureReason.UNAUTHORIZED)
        return api.requestUrl(
                URL("$server/ocs/v2.php/cloud/capabilities?format=json"),
                headers = mapOf("OCS-APIRequest" to "true"),
                parse = ::parseThemeColor,
            )
            .map { color -> storageManager.updateSettings { it.serverThemeColor = color } }
    }

    private fun parseThemeColor(json: String): String =
        Gson()
            .fromJson(json, JsonObject::class.java)
            .getAsJsonObject("ocs")
            ?.getAsJsonObject("data")
            ?.getAsJsonObject("capabilities")
            ?.getAsJsonObject("theming")
            ?.get("color")
            ?.asString
            .orEmpty()

    /**
     * Counts the changes this device has made to passwords on the server.
     *
     * A list asked for before a change and answered after it does not have the change in it. Stored as it came, it
     * would undo what the user just did until the next sync: a star gone again, a deleted entry back in the list.
     * The count is how [pullPasswords] tells that the list it is holding was overtaken.
     */
    private val passwordChanges = AtomicInteger()

    suspend fun pullPasswords(): ApiResult<Unit> {
        repeat(STALE_LIST_RETRIES) {
            val before = passwordChanges.get()
            val list =
                // Asked for with the ids of each password's tags, which the plain list leaves out.
                api.request("password/list", "POST", mapOf("details" to "model+tag-ids")) { parseList<Password>(it) }
                    .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            if (list.failureOrNull() != null || passwordChanges.get() == before) {
                return list.map { storageManager.setPasswords(e2eSessionManager.decryptPasswords(it)) }
            }
        }
        // Changes kept arriving. What is stored already has each of them, so it is the better list to keep.
        return ApiResult.Success(Unit)
    }

    suspend fun pullFolders(): ApiResult<Unit> =
        api.request("folder/list", parse = { parseList<Folder>(it) })
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .map { storageManager.setFolders(e2eSessionManager.decryptFolders(it)) }

    suspend fun pullShares(): ApiResult<Unit> =
        api.request("share/list", parse = { parseList<SharesItem>(it) })
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .map(storageManager::setShares)

    suspend fun pullTags(): ApiResult<Unit> =
        api.request("tag/list", parse = { parseList<Tag>(it) })
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .map { storageManager.setTags(e2eSessionManager.decryptTags(it)) }

    /** Makes a tag; the list of tags is fetched again when it worked, which is where its id comes from. */
    suspend fun createTag(label: String, color: String): ApiResult<Unit> {
        val tag = e2eSessionManager.encrypt(Tag(label = label, color = color))
        return api.call(
                "tag/create",
                "POST",
                mapOf("label" to tag.label, "color" to tag.color, "cseKey" to tag.cseKey, "cseType" to tag.cseType),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) pullTags() }
    }

    /** Gives [tag] a new name or colour. */
    suspend fun updateTag(tag: Tag, label: String, color: String): ApiResult<Unit> {
        val encrypted = e2eSessionManager.encrypt(tag.copy(label = label, color = color))
        return api.call(
                "tag/update",
                "PATCH",
                mapOf(
                    "id" to tag.id,
                    "label" to encrypted.label,
                    "color" to encrypted.color,
                    "revision" to tag.revision,
                    // Sent back as they are: the server takes a field an update leaves out as switched off.
                    "favorite" to tag.favorite,
                    "hidden" to tag.hidden,
                    "cseKey" to encrypted.cseKey,
                    "cseType" to encrypted.cseType,
                ),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) pullTags() }
    }

    /**
     * Deletes [tag], which takes it off every password. Once, which moves it to the server's trash, where the web
     * interface can still bring it back.
     */
    suspend fun deleteTag(tag: Tag): ApiResult<Unit> =
        api.call("tag/delete", "DELETE", mapOf("id" to tag.id))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess {
                pullTags()
                pullPasswords()
            }

    /**
     * Gives every entry that carries a passkey the passkey tag, making the tag first where the account has none.
     *
     * Done here, on every sync, rather than where a passkey is saved: this way it also reaches the passkeys saved
     * before there was a tag, and those another device made. An entry already tagged costs nothing, and nothing
     * here may fail a sync: the tag is a convenience, and what did not work is tried again next time.
     */
    private suspend fun tagPasskeyEntries() {
        val entries = storageManager.passwords.value
        if (PasskeyTag.missingOn(entries, PasskeyTag.find(tags.value)?.id).isEmpty()) return
        val tag =
            PasskeyTag.find(tags.value)
                ?: run {
                    if (!createTag(PasskeyTag.LABEL, PasskeyTag.COLOR).isSuccess) return
                    PasskeyTag.find(tags.value) ?: return
                }
        for (entry in PasskeyTag.missingOn(entries, tag.id)) {
            if (!updatePassword(entry, entry.tags + tag.id).isSuccess) break
        }
    }

    /**
     * Takes the passkey tag off every entry and deletes it, for an account whose owner switched the tagging off.
     *
     * On every sync like its counterpart, so what failed is tried again, and so a tag another device put back
     * before it heard of the choice goes too. The tag is only deleted once no entry of this account carries it.
     */
    private suspend fun untagPasskeyEntries() {
        val tag = PasskeyTag.find(tags.value) ?: return
        for (entry in PasskeyTag.carriedBy(storageManager.passwords.value, tag.id)) {
            if (!updatePassword(entry, entry.tags - tag.id).isSuccess) return
        }
        // Twice: the first delete only moves a tag to the server's trash, where it would sit for good.
        repeat(2) {
            val deleted =
                api.call("tag/delete", "DELETE", mapOf("id" to tag.id))
                    .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            if (!deleted.isSuccess) return
        }
        pullTags()
    }

    /** The trash is not part of the list: the server only hands it out when asked for it by name. */
    suspend fun pullTrash(): ApiResult<Unit> =
        api.request("password/find", "POST", mapOf("criteria" to mapOf("trashed" to true))) { parseList<Password>(it) }
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .map { storageManager.setTrash(e2eSessionManager.decryptPasswords(it)) }

    /** Takes [password] back out of the trash, to where it was. */
    suspend fun restoreFromTrash(password: Password): ApiResult<Unit> =
        api.call("password/restore", "PATCH", mapOf("id" to password.id))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess {
                passwordChanges.incrementAndGet()
                storageManager.removeFromTrash(password)
                pullPasswords()
            }

    /**
     * Removes a trashed [password] for good. The revision is what tells the server that this request knows the entry
     * is in the trash; without it the server would trash it a second time and keep it.
     */
    suspend fun deleteFromTrash(password: Password): ApiResult<Unit> =
        api.call("password/delete", "DELETE", mapOf("id" to password.id, "revision" to password.revision))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess { storageManager.removeFromTrash(password) }

    /** Fetches any favicons that are not cached yet. Cancellable. */
    suspend fun downloadFavicons() = faviconDownloader.downloadMissing()

    // ---------------------------------------------------------------- passwords

    /** Where a newly created password ended up. */
    enum class Created {
        ON_SERVER,

        /** The server could not be reached, so the password waits on this device for the next sync. */
        QUEUED,
    }

    /**
     * Creates [password] on the server, or queues it when the server cannot be reached.
     *
     * Only a network failure queues. Anything the server actually answered - a rejected session, a refused entry - is
     * reported as it is, because trying the same request again later would get the same answer.
     */
    suspend fun createPassword(password: Password): ApiResult<Created> =
        when (val result = upload(password)) {
            is ApiResult.Success -> {
                pullPasswords()
                ApiResult.Success(Created.ON_SERVER)
            }
            is ApiResult.Failure ->
                if (result.reason == FailureReason.NETWORK) {
                    pendingPasswords.add(password)
                    storageManager.refreshPendingPasswords()
                    ApiResult.Success(Created.QUEUED)
                } else {
                    result
                }
        }

    /**
     * Puts [password] in the upload queue without trying the server first, and returns it as it is now listed.
     *
     * For a caller that cannot wait for a server: the entry exists on this device at once and goes up with the
     * next [sync].
     */
    fun queue(password: Password): Password =
        pendingPasswords.add(password).also { storageManager.refreshPendingPasswords() }

    /** Whether anything made on this device is still waiting to be uploaded. */
    fun hasQueued(): Boolean = pendingPasswords.all().isNotEmpty() || pendingPasskeys.all().isNotEmpty()

    /** A passkey waiting for an entry on the server, by the passkey's id, or null when none does. */
    fun waitingPasskey(passkeyId: String): WaitingPasskey? = pendingPasskeys.find(passkeyId)

    /** Queues [passkey] for [entry], where it is listed from now on; it goes up with the next [sync]. */
    fun queue(passkey: Passkey, entry: Password) {
        pendingPasskeys.add(passkey, entry.id)
        storageManager.refreshPendingPasswords()
    }

    /** Takes a passkey out of the queue: it was deleted before it ever reached the server. */
    fun dropWaitingPasskey(passkeyId: String) {
        pendingPasskeys.remove(passkeyId)
        storageManager.refreshPendingPasswords()
    }

    /**
     * Puts the passkeys that were made without waiting for the server onto their entries.
     *
     * An entry that is gone or can no longer be edited is no reason to lose a passkey a site already knows: it
     * gets an entry of its own instead. Anything else the server refuses stays queued, like a queued password.
     */
    private suspend fun uploadPendingPasskeys() {
        val waiting = pendingPasskeys.all().ifEmpty { return }
        var madeEntries = false
        for (item in waiting) {
            val entry = storageManager.passwords.value.firstOrNull { it.id == item.entry && it.editable }
            val fields = entry?.let { PasskeyFields.write(it.customFields, item.passkey) }
            val result =
                if (entry == null || fields == null) {
                    upload(PasskeyFields.newEntry(item.passkey, PasswordGenerator.generate(settings.value)))
                        .onSuccess { madeEntries = true }
                } else {
                    updatePassword(entry.copy(customFields = fields))
                }
            if (result.isSuccess) pendingPasskeys.remove(item.passkey.id)
            else if (result.failureOrNull()?.reason == FailureReason.NETWORK) break
        }
        if (madeEntries) pullPasswords() else storageManager.refreshPendingPasswords()
    }

    private suspend fun upload(password: Password): ApiResult<Unit> {
        val payload = e2eSessionManager.encrypt(password.copy(hash = sha1(password.password)))
        // Tags and the star go along only when there are any: the server's defaults are "none" for both.
        val extras =
            buildMap<String, Any> {
                if (password.tags.isNotEmpty()) put("tags", password.tags)
                if (password.favorite) put("favorite", true)
            }
        return api.call("password/create", "POST", passwordBody(payload) + extras)
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess { passwordChanges.incrementAndGet() }
    }

    /**
     * Sends up what was created while the server was out of reach.
     *
     * Stops at the first network failure, since the rest would fail the same way. An entry the server refuses stays
     * queued and visible rather than being dropped: it is the only copy there is.
     */
    private suspend fun uploadPendingPasswords() {
        for (waiting in pendingPasswords.all()) {
            val result = upload(waiting.copy(id = "", status = 0))
            if (result.isSuccess) pendingPasswords.remove(waiting)
            else if (result.failureOrNull()?.reason == FailureReason.NETWORK) break
        }
    }

    /**
     * @param tags the ids of the tags the password should carry from now on, or null to leave its tags alone.
     *   Left alone is the default and not a formality: the list the app holds leaves out tags the server hides,
     *   so sending it back with every edit would quietly take those off.
     */
    suspend fun updatePassword(password: Password, tags: List<String>? = null): ApiResult<Unit> {
        val password = if (tags == null) password else password.copy(tags = tags)
        if (PendingPasswordStore.isPending(password)) {
            pendingPasswords.replace(password)
            storageManager.refreshPendingPasswords()
            return ApiResult.Success(Unit)
        }
        val payload = e2eSessionManager.encrypt(password.copy(hash = sha1(password.password)))
        // The server reads an empty list as "no change", so taking the last tag off is said with one id that is no
        // tag's: the empty string, which it skips. Checked against a live server; an unknown id would be an error.
        val tagChange = if (tags == null) emptyMap() else mapOf("tags" to tags.ifEmpty { listOf(NO_TAG) })
        val body = passwordBody(payload) + mapOf("id" to password.id, "favorite" to password.favorite) + tagChange
        return api.call("password/update", "PATCH", body)
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess {
                passwordChanges.incrementAndGet()
                pendingPasskeys.settle(password)
                storageManager.replacePassword(password)
                carryAcrossIfShared(password)
            }
    }

    suspend fun deletePassword(password: Password): ApiResult<Unit> =
        if (PendingPasswordStore.isPending(password)) {
            pendingPasswords.remove(password)
            storageManager.refreshPendingPasswords()
            ApiResult.Success(Unit)
        } else {
            deleteOnServer(password)
        }

    private suspend fun deleteOnServer(password: Password): ApiResult<Unit> =
        // With the revision, so that an entry somebody else has meanwhile moved to the trash is not deleted for good
        // by this: the server only destroys a trashed entry for a request that knows it is trashed.
        api.call(
                "password/delete",
                "DELETE",
                mapOf("id" to password.id) +
                    if (password.revision.isBlank()) emptyMap() else mapOf("revision" to password.revision),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .onSuccess {
                passwordChanges.incrementAndGet()
                storageManager.removePassword(password)
                carryAcrossIfShared(password)
                // It is in the trash now, under a new revision that only the server knows.
                pullTrash()
            }

    private fun passwordBody(password: Password): Map<String, Any> =
        mapOf(
            "password" to password.password,
            "label" to password.label,
            "username" to password.username,
            "url" to password.url,
            "notes" to password.notes,
            "customFields" to password.customFields,
            "folder" to password.folder,
            "hash" to password.hash,
            "cseKey" to password.cseKey,
            "cseType" to password.cseType,
        )

    // ------------------------------------------------------------------ folders

    suspend fun createFolder(label: String, parent: String): ApiResult<Unit> {
        val folder = e2eSessionManager.encrypt(Folder(label = label, parent = parent))
        return api.call(
                "folder/create",
                "POST",
                mapOf(
                    "label" to folder.label,
                    "parent" to parent,
                    "cseKey" to folder.cseKey,
                    "cseType" to folder.cseType,
                ),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) pullFolders() }
    }

    suspend fun updateFolder(folder: Folder, label: String, parent: String): ApiResult<Unit> {
        val encrypted = e2eSessionManager.encrypt(folder.copy(label = label, parent = parent))
        return api.call(
                "folder/update",
                "PATCH",
                mapOf(
                    "id" to folder.id,
                    "label" to encrypted.label,
                    "parent" to parent,
                    "revision" to folder.revision,
                    // Sent back as they are: the server takes a field an update leaves out as switched off.
                    "favorite" to folder.favorite,
                    "hidden" to folder.hidden,
                    "cseKey" to encrypted.cseKey,
                    "cseType" to encrypted.cseType,
                ),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) pullFolders() }
    }

    suspend fun deleteFolder(folder: Folder): ApiResult<Unit> =
        api.call("folder/delete", "DELETE", mapOf("id" to folder.id, "revision" to folder.revision))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) pullFolders() }

    /**
     * Every folder that may not become [folder]'s parent: itself plus all of its descendants.
     *
     * Without this a folder could be moved underneath its own child, producing a cycle.
     */
    fun invalidParentsFor(folder: Folder): Set<String> = FolderTree.selfAndDescendants(folders.value, folder.id)

    // ------------------------------------------------------------------- shares

    suspend fun createShare(password: Password, receiverId: String): ApiResult<Unit> {
        if (password.cseType == CseCryptoManager.CSE_TYPE) {
            return ApiResult.Failure(FailureReason.SHARING_UNAVAILABLE)
        }
        return api.call(
                "share/create",
                "POST",
                mapOf("password" to password.id, "receiver" to receiverId, "editable" to false, "shareable" to false),
            )
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) refreshSharesAfterChange() }
    }

    /**
     * Has the server act on a share that was just created or changed, then reads the shares back.
     *
     * Without the first step the recipient sees nothing until the server's next cron tick. Its failure is not
     * reported: the share itself went through, and the server will still get to it on its own schedule.
     */
    /**
     * Has the server pass a change to a shared password on to the people it is shared with.
     *
     * The same job that creates a share also carries edits across and removes the other side's copy after a
     * delete; left alone it runs on the server's own schedule, minutes later.
     */
    private suspend fun carryAcrossIfShared(password: Password) {
        if (password.shared || !password.share.isNullOrBlank()) api.runSharingJob()
    }

    private suspend fun refreshSharesAfterChange() {
        api.runSharingJob()
        pullShares()
    }

    suspend fun updateShare(shareId: String, editable: Boolean, shareable: Boolean): ApiResult<Unit> {
        // An expiry set on the web is sent back as it is: the server clears one that an update leaves out.
        val expires = (shares.value.firstOrNull { it.id == shareId }?.expires as? Number)?.toLong()
        val body = mapOf("id" to shareId, "editable" to editable, "shareable" to shareable)
        return api.call("share/update", "PATCH", if (expires == null) body else body + ("expires" to expires))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) refreshSharesAfterChange() }
    }

    suspend fun revokeShare(shareId: String): ApiResult<Unit> =
        api.call("share/delete", "DELETE", mapOf("id" to shareId))
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .also { if (it.isSuccess) refreshSharesAfterChange() }

    suspend fun searchShareRecipients(search: String, limit: Int = 20): ApiResult<Map<String, String>> {
        val encoded = URLEncoder.encode(search, Charsets.UTF_8.name())
        val safeLimit = limit.coerceIn(1, 255)
        return api.request("share/partners?search=$encoded&limit=$safeLimit") {
            Gson().fromJson(it, object : TypeToken<Map<String, String>>() {}.type) ?: emptyMap()
        }
    }

    // ------------------------------------------------------------------ settings

    private val _settingsChoice = MutableStateFlow(false)

    /**
     * True while the user has to say whose settings count: this device has some of its own, the server holds
     * others, and they have never been reconciled. Answered with [chooseSettings].
     */
    val settingsChoice: StateFlow<Boolean> = _settingsChoice.asStateFlow()

    /** What the server held when the question came up. */
    private var settingsOnServer: JsonObject? = null

    /**
     * What this device's settings would be with the server's put over them: the other side of [settingsChoice],
     * for showing what an answer changes. Null when nothing is being asked.
     */
    fun settingsAsOnServer(): Settings? =
        settingsOnServer?.let { remote ->
            Gson().fromJson(Gson().toJson(settings.value), Settings::class.java).also {
                SettingsSync.applyTo(it, remote)
            }
        }

    /** Reconciles the shared settings with the server now, for a change the user has just made. */
    suspend fun syncSettings() = syncMutex.withLock { syncSettingsLocked() }

    /**
     * Brings the shared settings of this device and the server together; see [SettingsSync].
     *
     * Nothing here may fail a sync. What did not work is tried again with the next one, and a store that cannot
     * be read, half written by another device at this moment, is left alone until then.
     */
    private suspend fun syncSettingsLocked() {
        val current = settings.value
        if (!current.loggedIn || !current.syncSettings) return
        val listed = listClientSettings() ?: return
        val remote =
            when (val stored = SettingsSync.decode(listed)) {
                SettingsSync.Stored.Unreadable -> return
                SettingsSync.Stored.Nothing -> null
                is SettingsSync.Stored.Values -> stored.values
            }
        val local = SettingsSync.snapshot(current)
        when (val step = SettingsSync.plan(SettingsSync.parse(current.settingsSyncBase), local, remote)) {
            is SettingsSync.Step.Keep -> agreeOn(step.values)
            is SettingsSync.Step.Push -> if (storeClientSettings(step.values, listed)) agreeOn(step.values)
            is SettingsSync.Step.Apply ->
                if (!step.push || storeClientSettings(step.values, listed)) {
                    val incoming = SettingsSync.incoming(local, step.values)
                    if (incoming.size() > 0) storageManager.updateSettings { SettingsSync.applyTo(it, incoming) }
                    agreeOn(step.values)
                }
            SettingsSync.Step.Ask -> {
                settingsOnServer = remote
                _settingsChoice.value = true
            }
        }
    }

    /** Settles [settingsChoice]: with [fromServer] this device takes the server's settings, without it sends its own. */
    suspend fun chooseSettings(fromServer: Boolean) =
        syncMutex.withLock {
            val remote = settingsOnServer ?: return@withLock
            val local = SettingsSync.snapshot(settings.value)
            if (fromServer) {
                storageManager.updateSettings { SettingsSync.applyTo(it, remote) }
                agreeOn(remote)
            } else {
                val values = SettingsSync.overwrite(remote, local)
                val listed = listClientSettings() ?: return@withLock
                if (!storeClientSettings(values, listed)) return@withLock
                agreeOn(values)
            }
            settingsOnServer = null
            _settingsChoice.value = false
        }

    /** Sends a change to the remembered autofill choices on its way, for one the user has just made. */
    suspend fun shareRememberedChoices() = syncMutex.withLock { syncRememberedChoices() }

    /**
     * Brings the remembered autofill choices of this device and the account's others together; see
     * [RememberedChoices]. They follow the switch for the settings.
     *
     * On an encrypted account they say which sites the user has passwords for, which the server is not to know,
     * so they go there sealed with the account's key, or not at all while that key is not at hand.
     */
    private suspend fun syncRememberedChoices() {
        if (!settings.value.loggedIn || !settings.value.syncSettings) return
        val secrecy = e2eSessionManager.secrecy()
        if (secrecy == E2eSessionManager.Secrecy.Unknown) return
        val sealed = secrecy as? E2eSessionManager.Secrecy.Sealed
        val listed = listClientSettings() ?: return

        val stored = listed[RememberedChoices.HEADER] as? String
        val header = ClientBlob.Header.parse(stored)
        val remote =
            when {
                stored == null -> RememberedChoices.Document()
                // From a version to come, half written, or sealed with a key that is not here: left alone.
                header == null -> return
                else ->
                    ClientBlob.unpack(header, header.pieceNames(RememberedChoices.HEADER).map { listed[it] as? String }, sealed?.open)
                        ?.let(RememberedChoices::parse) ?: return
            }
        val merged = RememberedChoices.merge(autofillLinkStore.together(), remote, System.currentTimeMillis())
        // Also when the content is the same but lies there readable on an account that has since been encrypted.
        val asItShouldBe = stored != null && header?.sealed == (sealed != null)
        if (merged != remote || (!asItShouldBe && (stored != null || merged != RememberedChoices.Document()))) {
            val named = ClientBlob.pack(merged.json(), sealed?.seal).named(RememberedChoices.HEADER)
            val sent = api.call("settings/set", "POST", named).also { it.failureOrNull()?.let(::handleSessionExpiry) }
            if (sent.isSuccess) {
                listed.keys
                    .filter { it.startsWith("${RememberedChoices.HEADER}.") && it !in named }
                    .takeIf { it.isNotEmpty() }
                    ?.let { api.call("settings/reset", "POST", it) }
            }
        }
        // Kept whether or not it could be sent: what the other devices chose is of use here either way.
        autofillLinkStore.keepShared(merged)
    }

    /** Stops or starts sharing the settings. Starting forgets what was agreed, so the two sides are compared anew. */
    fun setSettingsSync(on: Boolean) {
        storageManager.updateSettings {
            it.syncSettings = on
            it.settingsSyncBase = ""
        }
        if (!on) _settingsChoice.value = false
    }

    private fun agreeOn(values: JsonObject) {
        val json = Gson().toJson(values)
        if (settings.value.settingsSyncBase != json) storageManager.updateSettings { it.settingsSyncBase = json }
    }

    /** The account's client settings by name; null when they could not be fetched. */
    private suspend fun listClientSettings(): Map<String, Any?>? =
        api.request("settings/list", "POST", mapOf("scopes" to listOf("client"))) { json ->
                // An account with none gets an empty list for an answer, not an empty object.
                val listed = JsonParser.parseString(json)
                if (!listed.isJsonObject) emptyMap()
                else listed.asJsonObject.entrySet().associate { (name, value) ->
                    name to value.takeIf { it.isJsonPrimitive }?.asString
                }
            }
            .also { it.failureOrNull()?.let(::handleSessionExpiry) }
            .valueOrNull()

    private suspend fun storeClientSettings(values: JsonObject, listed: Map<String, Any?>): Boolean {
        val encoded = SettingsSync.encode(values)
        val stored =
            api.call("settings/set", "POST", encoded).also { it.failureOrNull()?.let(::handleSessionExpiry) }
        if (!stored.isSuccess) return false
        // Pieces of a longer copy than this one. Leaving them does no harm, so whether this works is not checked.
        SettingsSync.leftOver(listed, encoded).takeIf { it.isNotEmpty() }?.let { api.call("settings/reset", "POST", it) }
        return true
    }

    // ------------------------------------------------------------------ account

    /** Revokes the app password server-side and wipes all local state. */
    suspend fun logout(): ApiResult<Unit> {
        val server = settings.value.server
        val result =
            if (server.isBlank()) {
                ApiResult.Success(Unit)
            } else {
                api.requestUrl(
                    URL("$server/ocs/v2.php/core/apppassword"),
                    method = "DELETE",
                    headers = mapOf("OCS-APIREQUEST" to "true"),
                ) {}
            }

        // A token the server already rejected is just as gone as one we revoked, so wipe either way.
        val revoked = result.isSuccess || result.failureOrNull()?.reason == FailureReason.UNAUTHORIZED
        if (revoked) wipe()
        return if (revoked) ApiResult.Success(Unit) else result
    }

    suspend fun clearCaches() {
        storageManager.clearOfflinePasswordCache()
        faviconStore.clear()
    }

    private fun wipe() {
        e2eSessionManager.reset()
        storageManager.deleteAllData()
        faviconStore.forget()
    }

    /** A 412 means the API session is gone; drop it so the next call re-authenticates. */
    private fun handleSessionExpiry(failure: ApiResult.Failure) {
        if (failure.reason == FailureReason.SESSION_EXPIRED) e2eSessionManager.invalidateSession()
    }

    private inline fun <reified T> parseList(json: String): List<T> =
        Gson().fromJson(json, object : TypeToken<List<T>>() {}.type) ?: emptyList()

    private fun sha1(input: String): String =
        MessageDigest.getInstance("SHA-1").digest(input.toByteArray()).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }

    private companion object {
        /** How often a list that a change overtook is asked for again before the stored one is kept. */
        const val STALE_LIST_RETRIES = 3

        /** Stands in for "no tags at all" in a tag list; see [updatePassword]. */
        const val NO_TAG = ""
    }
}
