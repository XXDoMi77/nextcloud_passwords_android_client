package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import com.dominikdomotor.nextcloudpasswords.data.PasswordCounts
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.PasswordRepository
import com.dominikdomotor.nextcloudpasswords.data.onSuccess
import com.dominikdomotor.nextcloudpasswords.data.PasswordSearch
import com.dominikdomotor.nextcloudpasswords.data.PasswordViews
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.dataclasses.tags.Tag
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.SecureClipboard
import com.dominikdomotor.nextcloudpasswords.ui.reportFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backs the password list: search, refresh, and creation. */
@HiltViewModel
class PasswordsViewModel
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: PasswordRepository,
    private val storageManager: StorageManager,
    private val uiMessageManager: UiMessageManager,
    private val clipboard: SecureClipboard,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /**
     * True while a sync worth showing is running, wherever it started.
     *
     * Shared across tabs, so pulling here and switching to the other list keeps showing progress. Covers the sync at
     * start-up as well as the ones the user asks for; only a silent refresh on returning from the background is left
     * out. See [PasswordRepository.isSyncVisible].
     */
    val isRefreshing: StateFlow<Boolean> = repository.isSyncVisible

    /**
     * True while search reordering should apply instantly.
     *
     * Results are re-ranked on every keystroke, and watching rows slide past each other while typing is distracting for
     * some people — so it is a preference rather than a fixed behaviour.
     */
    val suppressSearchAnimation: StateFlow<Boolean> =
        combine(repository.settings, _query) { settings, query -> query.isNotEmpty() && !settings.animateSearchResults }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    /** Whether the search is a floating button and the title bar is left out, or the search sits in a title bar. */
    val floatingSearch: StateFlow<Boolean> =
        repository.settings
            .map { it.floatingSearchButton }
            .stateIn(viewModelScope, SharingStarted.Eagerly, repository.settings.value.floatingSearchButton)

    /** The row of views: which are offered, which one is showing, and where the row sits. */
    data class Views(val offered: List<PasswordView>, val showing: PasswordView, val atTop: Boolean)

    /** The view picked by hand since the app started; null until one is, and then the setting no longer decides. */
    private val pickedView = MutableStateFlow<PasswordView?>(null)

    val views: StateFlow<Views> =
        combine(repository.settings, pickedView) { settings, picked ->
                val offered = PasswordViews.offered(settings.passwordViews)
                Views(
                    offered,
                    PasswordViews.showing(offered, picked, PasswordViews.start(settings)),
                    settings.passwordViewsAtTop,
                )
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, Views(listOf(PasswordView.ALL), PasswordView.ALL, false))

    fun show(view: PasswordView) {
        pickedView.value = view
        // Only written when it will be read: the settings are one encrypted document, saved whole.
        val settings = repository.settings.value
        if (settings.rememberPasswordView && settings.lastPasswordView != view) {
            storageManager.updateSettings { it.lastPasswordView = view }
        }
    }

    /** The tag the tagged passwords are narrowed to; null shows all of them. */
    private val pickedTag = MutableStateFlow<String?>(null)

    /** The second row, under the tags view only: the tags there are, and the one picked. */
    data class TagRow(val tags: List<Tag>, val picked: String?)

    val tagRow: StateFlow<TagRow?> =
        combine(repository.tags, pickedTag, views) { tags, picked, views ->
                if (views.showing != PasswordView.TAGS) null
                else TagRow(tags, picked?.takeIf { id -> tags.any { it.id == id } })
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Picks [id], or lets go of it when it is the one already picked. */
    fun pickTag(id: String) {
        pickedTag.value = id.takeIf { it != pickedTag.value }
    }

    val items: StateFlow<List<Password>> =
        combine(repository.passwords, repository.trash, _query, views, tagRow) { passwords, trash, query, views, tagRow
                ->
                PasswordSearch.filter(PasswordViews.filter(passwords, views.showing, trash, tagRow?.picked), query)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    /** How many passwords each offered view lists, for its chip. */
    val viewCounts: StateFlow<Map<PasswordView, Int>> =
        combine(repository.passwords, repository.trash, views, repository.settings) { passwords, trash, views, settings
                ->
                if (settings.showCounts) PasswordCounts.perView(passwords, trash, views.offered) else emptyMap()
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    /** How many passwords the list shows, and out of how many: the two differ while a view or a search narrows it. */
    data class Shown(val listed: Int, val all: Int, val visible: Boolean)

    val shown: StateFlow<Shown> =
        combine(items, repository.passwords, repository.trash, views, repository.settings) {
                items,
                passwords,
                trash,
                views,
                settings ->
                // The trash is no part of the passwords, so it is counted against itself.
                val all = if (views.showing == PasswordView.TRASH) trash.size else passwords.size
                Shown(items.size, all, settings.showCounts)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), Shown(0, 0, false))

    init {
        // Cold-start and return-to-foreground syncing is handled by ForegroundSyncCoordinator, so
        // switching to this tab does not re-fetch anything.
        viewModelScope.launch { repository.load() }
    }

    private var warmUpJob: Job? = null

    /**
     * Decodes cached favicons in the given order, restarting if the visible range changes.
     *
     * The list passes the rows on screen first, so those resolve immediately while the rest keep loading behind them.
     */
    fun warmFavicons(orderedIds: List<String>) {
        warmUpJob?.cancel()
        warmUpJob = viewModelScope.launch { repository.warmFavicons(orderedIds) }
    }

    fun search(query: String) {
        _query.value = query
    }

    /** A refresh the user asked for, so it confirms success; the automatic ones stay quiet. */
    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            if (repository.sync(showProgress = true).reportFailure(uiMessageManager).isSuccess) {
                uiMessageManager.show(R.string.password_list_fetch_successful)
            }
            // Deliberately after the indicator clears: favicons are rate limited server-side and can
            // take a while, which used to keep pull-to-refresh spinning long after the data arrived.
            downloadFavicons()
        }
    }

    fun copyUsername(password: Password) = clipboard.copy(password.username, "username")

    fun copyPassword(password: Password) = clipboard.copy(password.password, "password")

    private suspend fun downloadFavicons() = repository.downloadFavicons()

    fun restoreFromTrash(password: Password) {
        viewModelScope.launch {
            repository
                .restoreFromTrash(password)
                .onSuccess { uiMessageManager.show(R.string.trash_restored) }
                .reportFailure(uiMessageManager)
        }
    }

    fun deleteFromTrash(password: Password) {
        viewModelScope.launch {
            repository
                .deleteFromTrash(password)
                .onSuccess { uiMessageManager.show(R.string.trash_deleted) }
                .reportFailure(uiMessageManager)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
