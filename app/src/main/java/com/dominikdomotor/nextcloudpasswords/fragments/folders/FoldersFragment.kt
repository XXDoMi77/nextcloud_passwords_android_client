package com.dominikdomotor.nextcloudpasswords.fragments.folders

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.databinding.FragmentFoldersBinding
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.fragments.BackHandler
import com.dominikdomotor.nextcloudpasswords.fragments.hideFloatingActionsOnScroll
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.FolderPicker
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordActionsViewModel
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordDetailsController
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.PasswordEditorSheet
import com.dominikdomotor.nextcloudpasswords.fragments.passwords.TagPicker
import com.dominikdomotor.nextcloudpasswords.fragments.setVisible
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.FaviconBinder
import com.dominikdomotor.nextcloudpasswords.ui.theme.themeColor
import com.dominikdomotor.nextcloudpasswords.ui.usePaletteStyle
import com.google.android.material.R as MaterialR
import com.google.android.material.textfield.TextInputLayout
import dagger.hilt.android.AndroidEntryPoint
import com.dominikdomotor.nextcloudpasswords.ui.slideInAsNewLevel
import jakarta.inject.Inject
import kotlinx.coroutines.launch
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder

@AndroidEntryPoint
class FoldersFragment : Fragment(), BackHandler {
    @Inject lateinit var uiMessageManager: UiMessageManager
    @Inject lateinit var faviconStore: FaviconStore

    private val viewModel: FoldersViewModel by viewModels()
    private val actionsViewModel: PasswordActionsViewModel by activityViewModels()

    private var _binding: FragmentFoldersBinding? = null
    private val binding
        get() = _binding!!

    private lateinit var adapter: FoldersRecyclerViewAdapter
    private var fastScroller: FastScroller? = null
    private var shownDepth: Int? = null
    private var pendingSlide: Boolean? = null
    private var rowAnimator: RecyclerView.ItemAnimator? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentFoldersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter =
            FoldersRecyclerViewAdapter(
                favicons = FaviconBinder(faviconStore, viewLifecycleOwner.lifecycleScope),
                onFolderOpen = { viewModel.open(it.id) },
                onFolderEdit = ::showFolderEditor,
                onFolderDelete = ::confirmDelete,
                onPasswordClick = { detailsController().show(it) },
                onCopyUsername = viewModel::copyUsername,
                onCopyPassword = viewModel::copyPassword,
            )
        binding.foldersList.layoutManager = LinearLayoutManager(requireContext())
        binding.foldersList.adapter = adapter
        binding.foldersList.hideFloatingActionsOnScroll(binding.addPassword, binding.addFolder)
        fastScroller = FastScrollerBuilder(binding.foldersList).usePaletteStyle(requireContext()).build()

        binding.addFolder.setOnClickListener { showFolderEditor(null) }
        binding.addFolder.contentDescription = getString(R.string.create_folder)
        binding.addPassword.setOnClickListener { showCreatePasswordDialog() }
        binding.addPassword.contentDescription = getString(R.string.create_password)
        binding.foldersPullRefresh.onRefresh = viewModel::refresh

        observeViewModel()
    }

    /** Back walks up the folder tree first; at the root the activity decides. */
    override fun handleBack(): Boolean = viewModel.navigateUp()

    override val handlesBack: Boolean
        get() = viewModel.canNavigateUp.value

    /**
     * One collector for the whole view lifecycle.
     *
     * Folder navigation flows through the view model's `currentFolderId`, so opening a folder no longer starts an
     * extra, never-cancelled collector the way calling `refresh()` used to.
     */
    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.items.collect { items -> adapter.submitList(items) {
                            updateFastScroller(items.size)
                            slidePendingList()
                        } }
                }
                launch { viewModel.breadcrumbs.collect(::renderBreadcrumbs) }
                launch {
                    viewModel.holds.collect { holds ->
                        binding.foldersCount.setVisible(holds.visible)
                        binding.foldersCount.text =
                            getString(
                                R.string.counts_joined,
                                resources.getQuantityString(R.plurals.folder_count, holds.folders, holds.folders),
                                resources.getQuantityString(R.plurals.password_count, holds.passwords, holds.passwords),
                            )
                    }
                }
                launch { faviconStore.updates.collect(adapter::notifyFaviconChanged) }
                launch { viewModel.isRefreshing.collect(binding.foldersSyncIndicator::setVisible) }
            }
        }
    }

    /**
     * The path and the list arrive separately, in either order. Sliding at once could slide the folder being left, so
     * the list is hidden and the slide starts with the next list - or shortly after, when that list was already here.
     *
     * Row animations are off for that one change. Otherwise the rows of the folder being left fade out one by one
     * inside the list that is sliding in, and the new level arrives wearing the old one's contents.
     */
    private fun slideListWhenItArrives(forwards: Boolean) {
        val list = binding.foldersList
        list.animate().cancel()
        list.alpha = 0f
        list.itemAnimator?.let { animator ->
            animator.endAnimations()
            rowAnimator = animator
            list.itemAnimator = null
        }
        pendingSlide = forwards
        list.postDelayed(::slidePendingList, LIST_ARRIVAL_GRACE_MILLIS)
    }

    private fun slidePendingList() {
        val forwards = pendingSlide ?: return
        pendingSlide = null
        val list = _binding?.foldersList ?: return
        list.slideInAsNewLevel(forwards)
        // A frame later, so the change that brought this list in is laid out without them.
        list.post { rowAnimator?.let { list.itemAnimator = it } }
    }

    private fun renderBreadcrumbs(path: List<Folder>) {
        // The path's length is the depth, so its change says which way the list just moved. Null the first time:
        // the screen appearing is not a step in either direction.
        shownDepth?.let { before -> if (path.size != before) slideListWhenItArrives(forwards = path.size > before) }
        shownDepth = path.size
        binding.breadcrumbContainer.removeAllViews()
        val currentId = viewModel.currentFolderId.value

        addBreadcrumb(getString(R.string.home), Folder.ROOT_ID, currentId)
        path.forEach { folder ->
            addSeparator()
            addBreadcrumb(folder.label, folder.id, currentId)
        }
        // The runnable holds the view, not the binding: it runs a frame later, and if the screen is torn down in
        // between - a theme change recreating the activity, say - the binding is already null and the app crashed
        // on the tab that was not even showing. Scrolling a detached view is harmless.
        binding.pathScroll.let { scroll -> scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) } }
    }

    private fun addBreadcrumb(label: String, id: String, currentId: String) {
        val density = resources.displayMetrics.density
        val isCurrent = id == currentId
        binding.breadcrumbContainer.addView(
            TextView(requireContext()).apply {
                text = label
                background = ContextCompat.getDrawable(requireContext(), R.drawable.folder_breadcrumb_background)
                gravity = Gravity.CENTER
                minHeight = (BREADCRUMB_HEIGHT_DP * density).toInt()
                setPadding((BREADCRUMB_PADDING_DP * density).toInt(), 0, (BREADCRUMB_PADDING_DP * density).toInt(), 0)
                setTextColor(
                    requireContext()
                        .themeColor(
                            if (isCurrent) MaterialR.attr.colorOnSurface else MaterialR.attr.colorOnSurfaceVariant
                        )
                )
                textSize = BREADCRUMB_TEXT_SIZE_SP
                if (!isCurrent) setOnClickListener { viewModel.open(id) }
            }
        )
    }

    private fun addSeparator() {
        val padding = (SEPARATOR_PADDING_DP * resources.displayMetrics.density).toInt()
        binding.breadcrumbContainer.addView(
            TextView(requireContext()).apply {
                text = getString(R.string.breadcrumb_separator)
                gravity = Gravity.CENTER
                minHeight = (BREADCRUMB_HEIGHT_DP * resources.displayMetrics.density).toInt()
                setPadding(padding, 0, padding, 0)
                setTextColor(requireContext().themeColor(MaterialR.attr.colorOnSurfaceVariant))
                textSize = BREADCRUMB_TEXT_SIZE_SP
            }
        )
    }

    private fun folderPicker() = FolderPicker(requireActivity()) { actionsViewModel.foldersSnapshot() }

    private fun tagPicker() = TagPicker(requireActivity(), actionsViewModel::tagsSnapshot, actionsViewModel)

    private fun detailsController() =
        PasswordDetailsController(requireActivity(), actionsViewModel, folderPicker(), uiMessageManager)

    private fun showCreatePasswordDialog() {
        PasswordEditorSheet(requireActivity(), actionsViewModel.settings, folderPicker(), tagPicker()).show(
            defaultFolderId = viewModel.currentFolderId.value
        ) { password, outcome ->
            // onFailed matters as much as onCreated: the sheet disables its fields while the request is in flight, so
            // without it a failed create would leave the user staring at a frozen form.
            actionsViewModel.create(password, onCreated = { outcome() }, onFailed = outcome::failed)
        }
    }

    private fun showFolderEditor(folder: Folder?) {
        val content = layoutInflater.inflate(R.layout.dialog_folder_editor, null)
        val nameLayout = content.findViewById<TextInputLayout>(R.id.folder_name_layout)
        val nameInput = content.findViewById<EditText>(R.id.folder_name)
        nameInput.setText(folder?.label.orEmpty())

        var parentId = folder?.parent?.takeIf { it.isNotBlank() } ?: viewModel.currentFolderId.value

        // A folder may not be moved into itself or any of its descendants; that would make a cycle.
        val excluded = folder?.let(viewModel::invalidParentsFor).orEmpty()
        if (folder != null && parentId in excluded) parentId = Folder.ROOT_ID

        // The parent is only worth asking about when editing. Creating a folder while standing in one
        // already says where it goes, so the picker only asked the user to restate where they were.
        val parentLayout = content.findViewById<TextInputLayout>(R.id.folder_parent_layout)
        if (folder == null) {
            parentLayout.visibility = View.GONE
        } else {
            val picker = folderPicker()
            val parentInput = content.findViewById<EditText>(R.id.folder_parent)
            parentInput.setText(picker.folderName(parentId))
            val openPicker =
                View.OnClickListener {
                    picker.show(excluded) { id, name ->
                        parentId = id
                        parentInput.setText(name)
                    }
                }
            parentInput.setOnClickListener(openPicker)
            parentLayout.setEndIconOnClickListener(openPicker)
        }

        val dialog = AppDialog(requireActivity())
        dialog
            .title(if (folder == null) R.string.create_folder else R.string.edit_folder)
            .scrollingContent(content)
            .button(R.string.cancel)
            .button(if (folder == null) R.string.create_folder else R.string.save, dismissOnClick = false) {
                val label = nameInput.text.toString().trim()
                when {
                    label.isEmpty() -> nameLayout.error = getString(R.string.folder_name_required)
                    folder == null -> {
                        viewModel.createFolder(label, parentId)
                        dialog.dismiss()
                    }
                    else -> {
                        viewModel.updateFolder(folder, label, parentId)
                        dialog.dismiss()
                    }
                }
            }
            .showCompact()
    }

    private fun confirmDelete(folder: Folder) {
        AppDialog(requireActivity())
            .message(getString(R.string.delete_folder_confirmation, folder.label))
            .button(R.string.cancel)
            .button(R.string.yes, destructive = true) { viewModel.deleteFolder(folder) }
            .showCompact()
    }

    private fun updateFastScroller(itemCount: Int) {
        fastScroller?.setPadding(0, 0, if (itemCount > FAST_SCROLL_THRESHOLD) 0 else OFF_SCREEN_PADDING, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        fastScroller = null
        _binding = null
    }

    private companion object {
        const val LIST_ARRIVAL_GRACE_MILLIS = 100L
        const val BREADCRUMB_HEIGHT_DP = 36
        const val BREADCRUMB_PADDING_DP = 12
        const val SEPARATOR_PADDING_DP = 6
        const val BREADCRUMB_TEXT_SIZE_SP = 14f
        const val FAST_SCROLL_THRESHOLD = 50
        const val OFF_SCREEN_PADDING = 10_000
    }
}
