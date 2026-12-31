package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.children
import com.google.android.material.chip.Chip
import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.ui.label
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.data.FaviconWarmUpOrder
import com.dominikdomotor.nextcloudpasswords.databinding.FragmentPasswordsBinding
import com.dominikdomotor.nextcloudpasswords.fragments.BackHandler
import com.dominikdomotor.nextcloudpasswords.fragments.hideFloatingActionsOnScroll
import com.dominikdomotor.nextcloudpasswords.fragments.setVisible
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import com.dominikdomotor.nextcloudpasswords.ui.PasswordListAdapter
import com.dominikdomotor.nextcloudpasswords.ui.usePaletteStyle
import dagger.hilt.android.AndroidEntryPoint
import jakarta.inject.Inject
import com.dominikdomotor.nextcloudpasswords.ui.fadeInAsReplacement
import kotlinx.coroutines.launch
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder

@AndroidEntryPoint
class PasswordsFragment : Fragment(), BackHandler {
    @Inject lateinit var uiMessageManager: UiMessageManager
    @Inject lateinit var faviconStore: FaviconStore

    private val viewModel: PasswordsViewModel by viewModels()
    private val actionsViewModel: PasswordActionsViewModel by activityViewModels()

    private var _binding: FragmentPasswordsBinding? = null
    private val binding
        get() = _binding!!

    private lateinit var adapter: PasswordListAdapter
    private lateinit var linearLayoutManager: LinearLayoutManager
    private var fastScroller: FastScroller? = null
    private var listAnimator: RecyclerView.ItemAnimator? = null

    /** Ids the list held before a create whose new row has not been found yet; null when nothing is waiting. */
    private var idsBeforeCreate: Set<String>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPasswordsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setUpToolbar()
        setUpList()
        setUpSearch()

        binding.passwordsPullRefresh.onRefresh = viewModel::refresh
        binding.addPasswordFloatingactionbutton.setOnClickListener { showCreatePasswordDialog() }
        binding.searchPasswordFloatingactionbutton.setOnClickListener { openSearch() }
        binding.root.viewTreeObserver.addOnGlobalLayoutListener(closeSearchWithKeyboard)

        observeViewModel()
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        showSearchInUse()
    }

    /**
     * Shows the search field again when the list is still filtered by what was typed into it.
     *
     * The query outlives this view, in the view model, and the field's being open does not: a view made anew, after
     * the screen was rebuilt behind another app, starts with the field hidden. That left a list narrowed to a few
     * entries, or to none, with nothing on screen to say why or to undo it. No keyboard comes up with it; the
     * search was not asked for just now.
     */
    private fun showSearchInUse() {
        val typed = binding.passwordSearchInput.text?.toString().orEmpty()
        val query = viewModel.query.value.ifEmpty { typed }
        if (query.isEmpty() || searching) return
        if (typed != query) binding.passwordSearchInput.setText(query)
        binding.passwordSearchLayout.visibility = View.VISIBLE
        renderSearchButton()
    }

    /** Back closes the search field first; otherwise the activity decides. */
    override val handlesBack: Boolean
        get() = _binding != null && searching

    override fun handleBack(): Boolean {
        if (_binding == null || !searching) return false
        closeSearch()
        return true
    }

    private fun setUpToolbar() {
        binding.passwordToolbar.apply {
            inflateMenu(R.menu.passwords_overview_menu)
            setOnMenuItemClickListener { item ->
                // Search is the only toolbar action: pulling refreshes, and the app also syncs on
                // its own when it comes to the foreground.
                if (item.itemId == R.id.search) {
                    openSearch()
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun setUpList() {
        adapter =
            PasswordListAdapter(
                favicons = FaviconBinder(faviconStore, viewLifecycleOwner.lifecycleScope),
                onClick = {
                    if (viewModel.views.value.showing == PasswordView.TRASH) askAboutTrashed(it)
                    else detailsController().show(it)
                },
                onCopyUsername = viewModel::copyUsername,
                onCopyPassword = viewModel::copyPassword,
            )
        binding.recyclerviewPasswords.apply {
            addItemDecoration(DividerItemDecoration(context, DividerItemDecoration.VERTICAL))
            setHasFixedSize(true)
            linearLayoutManager = LinearLayoutManager(context).apply { initialPrefetchItemCount = PREFETCH_ITEMS }
            layoutManager = linearLayoutManager
            adapter = this@PasswordsFragment.adapter
            hideFloatingActionsOnScroll(
                binding.addPasswordFloatingactionbutton,
                binding.searchPasswordFloatingactionbutton,
            )
        }
        listAnimator = binding.recyclerviewPasswords.itemAnimator
        fastScroller = FastScrollerBuilder(binding.recyclerviewPasswords).usePaletteStyle(requireContext()).build()
        binding.recyclerviewPasswords.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    // Re-prioritise once the user settles somewhere new in the list.
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        warmFaviconsVisibleFirst()
                        adapter.playPendingHighlight()
                    }
                }
            }
        )
    }

    /**
     * Asks for every cached favicon, rows on screen first.
     *
     * All of them get decoded, not only the visible ones — but one at a time and in this order, so what the user is
     * looking at resolves immediately and the rest fill in behind it.
     */
    private fun warmFaviconsVisibleFirst() {
        if (_binding == null) return
        val ids = adapter.currentList.map { it.id }
        if (ids.isEmpty()) return

        val first = linearLayoutManager.findFirstVisibleItemPosition()
        val last = linearLayoutManager.findLastVisibleItemPosition()
        val ordered =
            if (first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) ids
            else FaviconWarmUpOrder.visibleFirst(ids, first, last)
        viewModel.warmFavicons(ordered)
    }

    private fun setUpSearch() {
        binding.passwordSearchInput.doAfterTextChanged { viewModel.search(it?.toString().orEmpty()) }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    var lastQuery: String? = null
                    var lastView: PasswordView? = null
                    viewModel.items.collect { items ->
                        // Every keystroke re-ranks the list, so the best match is row 0 — but the RecyclerView keeps
                        // whatever offset it had and would leave the user looking at the middle of the results.
                        // Only on a query change: a background sync must not yank the list out from under them.
                        val query = viewModel.query.value
                        val view = viewModel.views.value.showing
                        // A different view is a different list, and is read from its top like a new search is.
                        val queryChanged = query != lastQuery || view != lastView
                        lastQuery = query
                        lastView = view
                        binding.passwordsViewEmpty.setVisible(
                            items.isEmpty() && query.isEmpty() && view != PasswordView.ALL
                        )
                        adapter.submitList(items) {
                            if (queryChanged) linearLayoutManager.scrollToPosition(0)
                            updateFastScroller(items.size)
                            // Wait for the layout pass the new list triggers: until it runs, the layout manager
                            // still reports positions from the previous list, so "visible first" would prioritise
                            // rows that have moved or disappeared.
                            _binding?.recyclerviewPasswords?.post {
                                warmFaviconsVisibleFirst()
                                revealPendingCreation()
                            }
                        }
                    }
                }
                launch { faviconStore.updates.collect(adapter::notifyFaviconChanged) }
                launch {
                    viewModel.suppressSearchAnimation.collect { suppress ->
                        binding.recyclerviewPasswords.itemAnimator = if (suppress) null else listAnimator
                    }
                }
                launch { viewModel.isRefreshing.collect(binding.passwordsSyncIndicator::setVisible) }
                launch { viewModel.views.collect(::renderViews) }
                launch { viewModel.viewCounts.collect { renderViewCounts() } }
                launch { viewModel.shown.collect(::renderShown) }
                launch { viewModel.tagRow.collect(::renderTags) }
                launch { viewModel.floatingSearch.collect { renderSearchButton() } }
            }
        }
    }

    /**
     * Shows the row of views as the settings want it: these chips, this one checked, in this place.
     *
     * With nothing but "All" to offer there is no row at all, and the list looks the way it did before views.
     */
    private fun renderViews(views: PasswordsViewModel.Views) {
        val row = binding.passwordViewsScroll
        val group = binding.passwordViews
        val wanted = views.offered.takeIf { it.size > 1 }.orEmpty()
        if (group.children.map { it.tag }.toList() != wanted) {
            group.removeAllViews()
            wanted.forEach { view ->
                val chip = layoutInflater.inflate(R.layout.password_view_chip, group, false) as Chip
                chip.id = View.generateViewId()
                chip.tag = view
                chip.setOnClickListener { viewModel.show(view) }
                group.addView(chip)
            }
        }
        renderViewCounts()
        group.children.forEach { (it as Chip).isChecked = it.tag == views.showing }
        // The row is wider than the screen once every view is offered, and the chosen one should not be off it.
        group.children
            .firstOrNull { it.tag == views.showing }
            ?.let { chosen -> row.post { chosen.requestRectangleOnScreen(Rect(0, 0, chosen.width, chosen.height)) } }
        row.setVisible(wanted.isNotEmpty())
        val rows = binding.passwordViewsRows
        val place = if (views.atTop) binding.passwordViewsTop else binding.passwordViewsBottom
        if (rows.parent !== place) {
            (rows.parent as ViewGroup).removeView(rows)
            place.addView(rows)
        }
        // The tags sit between the views and the list, whichever side of the list the views are on.
        val viewsFirst = views.atTop
        if ((rows.getChildAt(0) === row) != viewsFirst) {
            rows.removeView(row)
            rows.addView(row, if (viewsFirst) 0 else rows.childCount)
        }
    }

    /** The row of tags under the tags view: one chip each, tapped to narrow the list and tapped again to widen it. */
    private fun renderTags(tagRow: PasswordsViewModel.TagRow?) {
        val group = binding.passwordTags
        val tags = tagRow?.tags.orEmpty()
        if (group.children.map { it.tag }.toList() != tags.map { it.id to it.label }) {
            group.removeAllViews()
            tags.forEach { tag ->
                val chip = layoutInflater.inflate(R.layout.password_view_chip, group, false) as Chip
                chip.id = View.generateViewId()
                chip.tag = tag.id to tag.label
                chip.text = tag.label
                chip.setOnClickListener { viewModel.pickTag(tag.id) }
                group.addView(chip)
            }
        }
        group.children.forEach { (it as Chip).isChecked = (it.tag as Pair<*, *>).first == tagRow?.picked }
        binding.passwordTagsScroll.setVisible(tags.isNotEmpty())
    }

    /** Writes each view's name on its chip, with how many passwords it lists once that is known. */
    private fun renderViewCounts() {
        val counts = viewModel.viewCounts.value
        binding.passwordViews.children.forEach { chip ->
            val view = chip.tag as PasswordView
            val name = getString(view.label)
            (chip as Chip).text = counts[view]?.let { getString(R.string.view_with_count, name, it) } ?: name
        }
    }

    /** The line above the list: how many passwords there are, or how many of them the list is narrowed to. */
    private fun renderShown(shown: PasswordsViewModel.Shown) {
        binding.passwordsCount.text =
            if (shown.listed == shown.all) {
                resources.getQuantityString(R.plurals.password_count, shown.all, shown.all)
            } else {
                resources.getQuantityString(R.plurals.password_count_shown, shown.all, shown.listed, shown.all)
            }
        binding.passwordsCount.setVisible(shown.visible && shown.all > 0)
    }

    /** A trashed password is not opened: it can be put back, or removed for good. */
    private fun askAboutTrashed(password: Password) {
        AppDialog(requireActivity())
            .title(R.string.password_view_trash)
            .message(getString(R.string.trash_entry_question, password.label))
            .button(R.string.cancel)
            .button(R.string.trash_delete_for_good, destructive = true) { viewModel.deleteFromTrash(password) }
            .button(R.string.trash_restore) { viewModel.restoreFromTrash(password) }
            .showCompact()
    }

    private val searching: Boolean
        get() = binding.passwordSearchLayout.visibility == View.VISIBLE

    /**
     * Puts the way into the search where the settings want it: a floating button and no title bar, or a title bar
     * with the search in it. While the search field is open it stands in for either.
     */
    private fun renderSearchButton() {
        val floating = viewModel.floatingSearch.value
        binding.passwordToolbar.setVisible(!floating && !searching)
        binding.searchPasswordFloatingactionbutton.apply {
            // Disabled is what keeps scrolling from bringing it back; see hideFloatingActionsOnScroll.
            isEnabled = floating && !searching
            if (isEnabled) show() else hide()
        }
    }

    /** Whether the keyboard has been up during this search, so that its going away means something. */
    private var keyboardSeen = false

    /**
     * Closes an empty search along with its keyboard, so one back gesture does both.
     *
     * The first back press with a keyboard up goes to the keyboard and never reaches the app, which left the empty
     * search field standing and wanting a second one. The keyboard going away is the only sign of it, so that is
     * what this watches - but only while this window has the focus: a sheet opened from a search result takes the
     * keyboard down as well, and the results behind it have to stay.
     */
    private val closeSearchWithKeyboard =
        ViewTreeObserver.OnGlobalLayoutListener {
            val views = _binding ?: return@OnGlobalLayoutListener
            if (!searching) {
                keyboardSeen = false
                return@OnGlobalLayoutListener
            }
            val keyboardUp = ViewCompat.getRootWindowInsets(views.root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            when {
                keyboardUp -> keyboardSeen = true
                !keyboardSeen -> Unit
                // Only an empty search goes with its keyboard. With something typed, putting the keyboard away is
                // how one gets to see the results it was covering.
                views.passwordSearchInput.hasWindowFocus() &&
                    views.passwordSearchInput.isFocused &&
                    views.passwordSearchInput.text.isNullOrEmpty() -> {
                    keyboardSeen = false
                    closeSearch()
                }
                // Taken down by something else; the search stays, and back closes it as it always did.
                else -> keyboardSeen = false
            }
        }

    private fun openSearch() {
        binding.passwordSearchLayout.visibility = View.VISIBLE
        renderSearchButton()
        binding.passwordSearchLayout.fadeInAsReplacement()
        binding.passwordSearchInput.requestFocus()
        binding.passwordSearchInput.post { insetsController()?.show(WindowInsetsCompat.Type.ime()) }
    }

    private fun closeSearch() {
        binding.passwordSearchInput.setText("")
        binding.passwordSearchLayout.visibility = View.GONE
        renderSearchButton()
        if (!viewModel.floatingSearch.value) binding.passwordToolbar.fadeInAsReplacement()
        insetsController()?.hide(WindowInsetsCompat.Type.ime())
    }

    private fun insetsController() =
        activity?.window?.let { WindowCompat.getInsetsController(it, binding.passwordSearchInput) }

    private fun folderPicker() = FolderPicker(requireActivity()) { actionsViewModel.foldersSnapshot() }

    private fun tagPicker() = TagPicker(requireActivity(), actionsViewModel::tagsSnapshot, actionsViewModel)

    private fun detailsController() =
        PasswordDetailsController(requireActivity(), actionsViewModel, folderPicker(), uiMessageManager)

    private fun showCreatePasswordDialog() {
        PasswordEditorSheet(requireActivity(), actionsViewModel.settings, folderPicker(), tagPicker()).show { password, outcome ->
            // The create call answers with nothing but success, so the new row is whichever id the list did not hold
            // before it.
            val idsBefore = adapter.currentList.mapTo(mutableSetOf()) { it.id }
            actionsViewModel.create(
                password,
                onCreated = {
                    outcome()
                    revealCreatedPassword(idsBefore)
                },
                onFailed = outcome::failed,
            )
        }
    }

    /**
     * Scrolls to the password that was just created and flashes it.
     *
     * The refreshed list may not have reached the adapter yet when the request returns, so the ids are kept and
     * [revealPendingCreation] tries again from the next list update.
     */
    private fun revealCreatedPassword(idsBefore: Set<String>) {
        if (!scrollToCreatedPassword(idsBefore)) idsBeforeCreate = idsBefore
    }

    private fun revealPendingCreation() {
        // One attempt only: a row that is not there by now is filtered out by the search, and a later sync must not
        // flash whatever it happens to bring in.
        val idsBefore = idsBeforeCreate ?: return
        idsBeforeCreate = null
        scrollToCreatedPassword(idsBefore)
    }

    private fun scrollToCreatedPassword(idsBefore: Set<String>): Boolean {
        val recyclerView = _binding?.recyclerviewPasswords ?: return true
        val index = adapter.currentList.indexOfFirst { it.id !in idsBefore }
        if (index < 0) return false
        adapter.highlight(adapter.currentList[index].id)
        recyclerView.smoothScrollToPosition(index)
        return true
    }

    /**
     * The fast scroller is only useful once the list is long enough to be worth dragging, so it is pushed off-screen
     * below that threshold.
     */
    private fun updateFastScroller(itemCount: Int) {
        fastScroller?.setPadding(0, 0, if (itemCount > FAST_SCROLL_THRESHOLD) 0 else OFF_SCREEN_PADDING, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding?.root?.viewTreeObserver?.removeOnGlobalLayoutListener(closeSearchWithKeyboard)
        adapter.cancelHighlight()
        idsBeforeCreate = null
        fastScroller = null
        listAnimator = null
        _binding = null
    }

    private companion object {
        const val PREFETCH_ITEMS = 10
        const val FAST_SCROLL_THRESHOLD = 50
        const val OFF_SCREEN_PADDING = 10_000
    }
}
