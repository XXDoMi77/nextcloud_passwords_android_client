package com.dominikdomotor.nextcloudpasswords.managers

import com.dominikdomotor.nextcloudpasswords.data.PendingPasskeyStore
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import android.util.Base64
import com.dominikdomotor.nextcloudpasswords.GF
import com.dominikdomotor.nextcloudpasswords.autofill.HintWords
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.Data
import com.dominikdomotor.nextcloudpasswords.dataclasses.Settings
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.dataclasses.shares.SharesItem
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The local source of truth: the encrypted data document plus the in-memory state derived from it.
 *
 * Everything is exposed as immutable [StateFlow] snapshots. Callers never receive the backing collections, so state can
 * only change through the mutator methods, each of which persists and republishes atomically.
 */
@Singleton
class StorageManager
@Inject
constructor(
    private val encryptedFileManager: EncryptedFileManager,
    private val pendingPasswords: PendingPasswordStore,
    private val pendingPasskeys: PendingPasskeyStore,
) {
    private val lock = Any()
    private var data: Data = Data()

    @Volatile private var loaded = false
    @Volatile var apiSessionToken: String = ""

    @Volatile private var upgradeNotice = false

    private val _passwords = MutableStateFlow<List<Password>>(emptyList())
    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    private val _shares = MutableStateFlow<List<SharesItem>>(emptyList())
    private val _tags = MutableStateFlow<List<Tag>>(emptyList())
    private val _trash = MutableStateFlow<List<Password>>(emptyList())
    private val _settings = MutableStateFlow(Settings())

    val passwords: StateFlow<List<Password>> = _passwords.asStateFlow()
    val folders: StateFlow<List<Folder>> = _folders.asStateFlow()
    val shares: StateFlow<List<SharesItem>> = _shares.asStateFlow()
    val tags: StateFlow<List<Tag>> = _tags.asStateFlow()
    val trash: StateFlow<List<Password>> = _trash.asStateFlow()
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /** False until the document has been read; before that [settings] holds defaults, not the user's choices. */
    val isLoaded: Boolean
        get() = loaded

    /**
     * Reads and decrypts the data document. Safe to call repeatedly; only the first call does work.
     *
     * A corrupt or undecryptable document is discarded rather than thrown, because this used to run in the constructor
     * and a failure there put the app into a crash loop with no way out.
     */
    suspend fun load() {
        if (loaded) return
        withContext(Dispatchers.IO) { synchronized(lock) { ensureLoadedLocked() } }
    }

    /**
     * Reads the document if that has not happened yet.
     *
     * Every mutator goes through this: a write that landed before [load] finished — the login service persisting
     * credentials, for instance — would otherwise save an empty document over the real one.
     */
    private fun ensureLoadedLocked() {
        if (loaded) return
        val startedAt = System.currentTimeMillis()
        // Asked before reading, because readData() answers null to two different questions: a fresh
        // install with no document, and a document that is there but cannot be read. Only the second
        // one owes the user an explanation, and since the AndroidX reader was removed that is exactly
        // what a file written by an older release now looks like.
        val hadDocument = encryptedFileManager.exists(Keys.DATA)
        val stored = readData()
        loaded = true

        if (hadDocument && (stored == null || stored.schemaVersion < SCHEMA_VERSION)) {
            discardForUpgradeLocked()
            return
        }

        data = stored ?: Data()
        migrateLegacyDefaults()
        publish()
        GF.println("Loaded ${data.passwords.size} passwords in ${System.currentTimeMillis() - startedAt} ms")
    }

    /**
     * Throws away a document written by an older version, leaving a fresh install.
     *
     * The alternative was to migrate it, and for this particular change the shapes do line up - but only by luck, and
     * checking that by hand for every future release is the kind of task that is fine until the once it is not.
     * Everything here is a cache of what the server already holds, so the cost of being wrong the other way is one
     * sign-in, which is why this is the safe direction.
     *
     * The account goes with it: the credentials live in this same document, so there is nothing left to sign in with.
     * [consumeUpgradeNotice] is how the login screen learns to explain that.
     */
    private fun discardForUpgradeLocked() {
        GF.println("Stored document predates this version's layout; clearing it and asking for a sign-in")
        data = Data()
        apiSessionToken = ""
        encryptedFileManager.deleteAllFiles()
        upgradeNotice = true
        writeData()
        publish()
    }

    /**
     * True once, if the last load discarded an older document.
     *
     * Read and cleared by the login screen, which is the only thing that needs it. In memory rather than on disk
     * because the wipe and the screen that reports it happen in the same process: the app cannot reach the login screen
     * without having loaded first.
     */
    fun consumeUpgradeNotice(): Boolean = upgradeNotice.also { upgradeNotice = false }

    /**
     * Re-reads the document from disk, discarding in-memory state.
     *
     * The autofill service runs in its own process and therefore has its own instance of this class, so it needs an
     * explicit way to pick up writes made by the main process.
     */
    fun reloadFromStorage(): Boolean =
        synchronized(lock) {
            val fresh = readData() ?: return@synchronized false
            data = fresh
            loaded = true
            publish()
            true
        }

    fun updateSettings(updateBlock: (Settings) -> Unit) = mutate {
        updateBlock(data.settings)
        val settings = data.settings
        if (settings.basicAuth.isEmpty() && settings.loggedIn) {
            val credentials = "${settings.username}:${settings.token}".toByteArray()
            settings.basicAuth = "Basic " + String(Base64.encode(credentials, Base64.NO_WRAP))
        }
    }

    /**
     * What the server sent is only kept while there is an account to keep it for.
     *
     * A sync that was still running when the user signed out answers after the wipe, and storing its lists then put
     * the signed-out account's passwords back on the device. The three setters below all refuse in that state.
     */
    fun setPasswords(updated: List<Password>) = mutate {
        if (!data.settings.loggedIn) return@mutate
        data.passwords = updated.sortedWith(compareBy(Collator.getInstance(Locale.getDefault())) { it.label })
    }

    fun setFolders(updated: List<Folder>) = mutate {
        if (!data.settings.loggedIn) return@mutate
        data.folders = updated.filterNot { it.trashed }.sortedBy { it.label.lowercase() }
    }

    fun setShares(updated: List<SharesItem>) = mutate { if (data.settings.loggedIn) data.shares = updated }

    fun setTags(updated: List<Tag>) = mutate {
        if (!data.settings.loggedIn) return@mutate
        data.tags = updated.filterNot { it.trashed || it.hidden }.sortedBy { it.label.lowercase() }
    }

    fun setTrash(updated: List<Password>) = mutate {
        if (!data.settings.loggedIn) return@mutate
        data.trash = updated.sortedWith(compareBy(Collator.getInstance(Locale.getDefault())) { it.label })
    }

    fun removeFromTrash(password: Password) = mutate { data.trash = data.trash.filterNot { it.id == password.id } }

    /** Replaces the stored copy of [updated] by id, leaving every other password untouched. */
    fun replacePassword(updated: Password) = mutate {
        data.passwords = data.passwords.map { if (it.id == updated.id) updated else it }
    }

    fun removePassword(password: Password) = mutate {
        data.passwords = data.passwords.filterNot { it.id == password.id }
    }

    /** Republishes after the queue of not-yet-uploaded passwords changed; nothing in the document did. */
    fun refreshPendingPasswords() = synchronized(lock) { publish() }

    fun clearOfflinePasswordCache() = mutate {
        data.passwords = emptyList()
        data.trash = emptyList()
    }

    fun deleteAllData() =
        mutate(persist = false) {
            data = Data()
            apiSessionToken = ""
            encryptedFileManager.deleteAllFiles()
        }

    private inline fun mutate(persist: Boolean = true, block: () -> Unit) {
        synchronized(lock) {
            ensureLoadedLocked()
            block()
            if (persist) writeData()
            publish()
        }
    }

    private fun readData(): Data? {
        if (!encryptedFileManager.exists(Keys.DATA)) return null
        return runCatching { Gson().fromJson(encryptedFileManager.read(Keys.DATA), Data::class.java) }
            .onFailure { GF.println("Could not parse the stored data document; starting from empty state") }
            .getOrNull()
    }

    private fun writeData() {
        // Stamped here rather than at each call site, so every file this app writes is tagged and no
        // future write can forget to.
        data.schemaVersion = SCHEMA_VERSION
        encryptedFileManager.store(Keys.DATA, Gson().toJson(data))
    }

    /**
     * Brings settings that were just put back to their defaults up to this version, as a first start does: the
     * defaults are those of the first release, and what later ones added to the lists comes from here.
     */
    fun bringDefaultsUpToDate() = mutate { migrateLegacyDefaults() }

    private fun migrateLegacyDefaults() {
        if (data.settings.includedSymbols == Settings.LEGACY_DEFAULT_SYMBOLS) {
            data.settings.includedSymbols = Settings.DEFAULT_SYMBOLS
            writeData()
        }
        val settings = data.settings
        if (settings.autofillWordsRevision < HintWords.REVISION) {
            val missing =
                (settings.autofillWordsRevision until HintWords.REVISION)
                    .flatMap { HintWords.USERNAME_WORDS_ADDED_SINCE[it].orEmpty() }
                    .filterNot { it in settings.autofillUsernameWords }
            settings.autofillUsernameWords = settings.autofillUsernameWords + missing
            settings.autofillWordsRevision = HintWords.REVISION
            writeData()
        }
        if (settings.passwordViewsRevision < PasswordViews.REVISION) {
            settings.passwordViews = PasswordViews.addedSince(settings.passwordViewsRevision, settings.passwordViews)
            settings.passwordViewsRevision = PasswordViews.REVISION
            writeData()
        }
    }

    private fun publish() {
        // What is waiting to be uploaded is listed with everything else: it can be read, filled and edited like any
        // other entry, it just has not been given a place on the server yet.
        // And a passkey waiting to be uploaded is on its entry already, for the same reason.
        val waiting = pendingPasswords.all()
        val held = pendingPasskeys.onto(data.passwords)
        _passwords.value =
            if (waiting.isEmpty()) held
            else (held + waiting).sortedWith(compareBy(Collator.getInstance(Locale.getDefault())) { it.label })
        _folders.value = data.folders
        _shares.value = data.shares
        _tags.value = data.tags
        _trash.value = data.trash
        _settings.value = data.settings.copy()
    }

    private companion object {
        /**
         * The layout of the stored document.
         *
         * Raise this whenever a change would make an older document read incorrectly rather than merely incompletely -
         * a renamed or retyped field, not an added one. Anything older is discarded and the user signs in again.
         */
        const val SCHEMA_VERSION = 1
    }
}
