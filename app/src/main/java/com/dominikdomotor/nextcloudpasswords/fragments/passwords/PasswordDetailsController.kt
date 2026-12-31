package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyTag
import android.annotation.SuppressLint
import com.dominikdomotor.nextcloudpasswords.data.PasswordUrls
import com.dominikdomotor.nextcloudpasswords.ui.offerWebPrefix
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.dominikdomotor.nextcloudpasswords.passkeys.PasskeyFields
import com.google.android.material.color.MaterialColors
import java.text.DateFormat
import java.util.Date
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.ui.slideDownWithBack
import com.dominikdomotor.nextcloudpasswords.data.PendingPasswordStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.CseCryptoManager
import com.dominikdomotor.nextcloudpasswords.managers.PasswordGenerator
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageDuration
import com.dominikdomotor.nextcloudpasswords.managers.UiMessageManager
import com.dominikdomotor.nextcloudpasswords.ui.padBottomForSystemBars
import com.dominikdomotor.nextcloudpasswords.ui.dismissIfAttached
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.dominikdomotor.nextcloudpasswords.ui.PasswordStatus
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.textfield.TextInputLayout

/**
 * The password details / edit bottom sheet.
 *
 * [Password] is immutable, so edits build a copy and hand it to the view model; the previous version mutated the shared
 * instance in place before the server had accepted the change.
 */
class PasswordDetailsController(
    private val activity: Activity,
    private val actions: PasswordActionsViewModel,
    private val folderPicker: FolderPicker,
    private val uiMessageManager: UiMessageManager,
) {
    /**
     * Inflated with a null root on purpose: the dialog is the parent, and it does not exist until this content is
     * handed to it.
     */
    @SuppressLint("InflateParams")
    fun show(password: Password) {
        val dialog = BottomSheetDialog(activity)
        val view = activity.layoutInflater.inflate(R.layout.password_edit_bottom_sheet_dialog, null)
        val fields = view.findViewById<LinearLayout>(R.id.myLinearLayout)
        // What the entry is by now, after whatever this card has already changed. The star, the folder, the tags
        // and the pencil each send the whole entry, so each has to start from the last one's result: starting
        // from the entry as it was opened, saving an edit took back a star given a moment before.
        val entry = Entry(password)

        view.findViewById<View>(R.id.nestedScrollView).padBottomForSystemBars()

        view.findViewById<View>(R.id.tableRowButtons).visibility = View.VISIBLE
        view.findViewById<View>(R.id.tableRowTitle).visibility = View.GONE
        view.findViewById<ImageButton>(R.id.imageButtonClose).apply {
            contentDescription = activity.getString(R.string.close)
            setOnClickListener { dialog.dismiss() }
        }

        val label = addField(fields, R.string.name, password.label, copyLabel = "name")
        val username = addField(fields, R.string.username, password.username, copyLabel = "username")
        val secret =
            addField(
                fields,
                R.string.password,
                password.password,
                copyLabel = "password",
                inputType =
                    InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_PASSWORD or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            )
        // Masked until asked for, so opening an entry next to someone else gives nothing away. The eye is the
        // same one the create sheet has; the setting only decides which way it starts.
        secret.layout.endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        secret.setEditable(false)
        if (!actions.settings.hidePasswords) secret.endIcon()?.performClick()
        val url = addField(fields, R.string.url, password.url, copyLabel = null)
        val notes =
            addField(
                    fields,
                    R.string.notes,
                    password.notes,
                    copyLabel = null,
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                )
                .also { it.input.minLines = NOTES_MIN_LINES }

        configureUrlAction(url)
        url.input.offerWebPrefix()

        val customFields =
            CustomFieldsSection(activity, fields, password.customFields, actions::copy, actions.settings.hidePasswords)

        // Held in one place so the folder picker knows whether it should PATCH immediately.
        var editing = false
        var selectedFolderId = password.folder

        val folderField = addField(fields, R.string.folder, folderPicker.folderName(password.folder), copyLabel = null)
        // Live even while the rest of the card is read-only, because picking a folder is its own request
        // rather than part of an edit. Not focusable, so a tap opens the picker instead of the keyboard.
        folderField.setEditable(true)
        folderField.input.isFocusable = false
        val pickFolder = {
            folderPicker.show(excluded = emptySet()) { id, name ->
                selectedFolderId = id
                folderField.input.setText(name)
                if (!editing) actions.update(entry.change { it.copy(folder = id) })
            }
        }
        folderField.input.setOnClickListener { pickFolder() }
        // Inside the box rather than beside it, matching the folder editor's field. The row's own action
        // button is for things that act on the value - copy, open - and the picker is not one of those.
        folderField.layout.apply {
            endIconMode = TextInputLayout.END_ICON_CUSTOM
            setEndIconDrawable(R.drawable.icon_folder_24)
            setEndIconContentDescription(R.string.choose_folder)
            setEndIconOnClickListener { pickFolder() }
        }

        addPasskey(fields, entry)
        configureTags(fields, entry)

        val editable = listOf(label, username, secret, url, notes)
        configureEditing(view, entry, editable, customFields, { editing = it }, { selectedFolderId })
        configureStatus(view, password)
        configureFavorite(view, entry)
        configureDelete(view, dialog, password)

        // Not for an entry still waiting to be uploaded either: the server has nothing to share yet.
        if (password.cseType != CseCryptoManager.CSE_TYPE && !PendingPasswordStore.isPending(password)) {
            PasswordShareController(activity, actions, uiMessageManager).addSection(password, fields)
        }

        addDates(fields, password)

        dialog.setContentView(view)
        dialog.openAtHeightFor(actions.settings)
        dialog.slideDownWithBack { dialog.cancel() }
        dialog.show()
    }

    /**
     * The tags field: the names of the password's tags, and a tap away from choosing others.
     *
     * Like the folder, a change here is its own request and is sent at once, whether or not the card is being
     * edited. Left out on an account with no tags, where there would be nothing to choose.
     */
    private fun configureTags(fields: LinearLayout, entry: Entry) {
        val picker = TagPicker(activity, actions::tagsSnapshot, actions)
        if (!picker.canChoose) return
        var chosen = entry.value.tags
        val field = addField(fields, R.string.password_view_tags, picker.names(chosen), copyLabel = null)
        field.setEditable(true)
        field.input.isFocusable = false
        // For a change of tags the card makes by itself, which the box has to follow.
        entry.showTags = { ids ->
            chosen = ids
            field.input.setText(picker.names(ids))
        }
        val pick = {
            picker.show(chosen) { ids ->
                chosen = ids
                field.input.setText(picker.names(ids))
                actions.setTags(entry.value, ids)
                entry.change { it.copy(tags = ids) }
            }
        }
        field.input.setOnClickListener { pick() }
        field.layout.apply {
            endIconMode = TextInputLayout.END_ICON_CUSTOM
            setEndIconDrawable(R.drawable.icon_label_24)
            setEndIconContentDescription(R.string.tags_choose)
            setEndIconOnClickListener { pick() }
        }
    }

    /**
     * Says that the entry carries a passkey, and is where it is deleted.
     *
     * Nothing else on the card would show it: its field is a hidden one, which the custom fields leave alone. The
     * site keeps listing the passkey until it is removed there too, which the question before deleting says.
     */
    private fun addPasskey(fields: LinearLayout, entry: Entry) {
        val passkey = PasskeyFields.read(entry.value.customFields) ?: return
        // To the second, and whether it has ever signed in: two passkeys made a moment apart, one of them never
        // taken in by the site, are told apart by nothing else.
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
        val waits = actions.passkeyWaits(passkey.id)
        val details =
            listOfNotNull(
                    passkey.rpId,
                    activity.getString(R.string.passkey_row_made, format.format(Date(passkey.created))),
                    if (passkey.firstUsed == 0L) activity.getString(R.string.passkey_row_not_used)
                    else activity.getString(R.string.passkey_row_first_used, format.format(Date(passkey.firstUsed))),
                    activity.getString(R.string.passkey_row_waiting).takeIf { waits },
                )
                .joinToString("\n")
        val row = addField(fields, R.string.passkey, details, copyLabel = null)
        row.input.apply {
            // Lines of facts rather than one value: it wraps instead of running off the side.
            isSingleLine = false
            maxLines = PASSKEY_ROW_LINES
        }
        if (!entry.value.editable) return
        row.action.apply {
            visibility = View.VISIBLE
            setImageResource(R.drawable.icon_delete_24)
            contentDescription = activity.getString(R.string.passkey_delete_confirm)
            setOnClickListener {
                AppDialog(activity)
                    .title(R.string.passkey_delete_title)
                    .message(
                        activity.getString(
                            R.string.passkey_delete_message,
                            passkey.rpId,
                            passkey.userName.ifEmpty { passkey.userDisplayName },
                        )
                    )
                    .button(R.string.cancel)
                    .button(R.string.passkey_delete_confirm, destructive = true) {
                        val without = PasskeyFields.write(entry.value.customFields, null) ?: return@button
                        // One the server never had is deleted by taking it out of the queue; there is nothing
                        // to change on the server.
                        if (actions.passkeyWaits(passkey.id)) {
                            actions.dropWaitingPasskey(passkey.id)
                            entry.change { it.copy(customFields = without) }
                        } else {
                            // The tag that said "has a passkey" goes with it. Null leaves the tags alone, for
                            // an entry that never had it.
                            val tag = PasskeyTag.find(actions.tagsSnapshot())?.id
                            val tags = entry.value.tags.takeIf { tag in it }?.minus(tag.orEmpty())
                            actions.update(entry.change { it.copy(customFields = without) }, tags = tags)
                            if (tags != null) {
                                entry.change { it.copy(tags = tags) }
                                entry.showTags?.invoke(tags)
                            }
                        }
                        fields.removeView(row.action.parent as View)
                    }
                    .showCompact()
            }
        }
    }

    /** When the entry was made and last changed, in small print under everything else. */
    private fun addDates(fields: LinearLayout, password: Password) {
        // An entry still waiting to be uploaded has neither yet.
        if (password.created <= 0) return
        // To the second: two entries made a moment apart, one by a retry, are told apart by nothing else.
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
        val day = { seconds: Int -> format.format(Date(seconds * MILLIS_PER_SECOND)) }
        val changed = password.edited.takeIf { it > 0 } ?: password.created
        fields.addView(
            TextView(activity).apply {
                id = R.id.password_dates
                text = activity.getString(R.string.password_dates, day(password.created), day(changed))
                textSize = DATES_TEXT_SIZE
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
                val side = resources.getDimensionPixelSize(R.dimen.spacing_horizontal)
                setPadding(side, side / 2, side, side)
            }
        )
    }

    private fun configureUrlAction(url: EditorField) {
        url.action.apply {
            visibility = View.VISIBLE
            setImageResource(R.drawable.icon_open_in_new_24)
            contentDescription = activity.getString(R.string.open_url)
            setOnClickListener {
                val value = url.input.text.toString().trim()
                if (value.isEmpty()) return@setOnClickListener
                // An app's login opens the app; anything else goes to whatever handles the address.
                val appPackage = PasswordUrls.appPackage(value)
                val intent =
                    if (appPackage != null) activity.packageManager.getLaunchIntentForPackage(appPackage)
                    else Intent(Intent.ACTION_VIEW, PasswordUrls.normalize(value).toUri())
                try {
                    if (intent == null) throw ActivityNotFoundException(appPackage)
                    activity.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    uiMessageManager.show(R.string.something_went_wrong_try_again)
                }
            }
            setOnLongClickListener {
                val value = url.input.text.toString().trim()
                if (value.isEmpty()) false else true.also { actions.copy(value, "url") }
            }
        }
    }

    private fun addField(
        container: LinearLayout,
        labelResId: Int,
        value: String,
        copyLabel: String?,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
    ): EditorField {
        val item =
            activity.layoutInflater.inflate(R.layout.password_edit_bottom_sheet_dialog_property_item, container, false)
        val inputLayout = item.findViewById<TextInputLayout>(R.id.property_input_layout).apply { setHint(labelResId) }
        val input =
            item.findViewById<EditText>(R.id.edittext_middle_left).apply {
                setText(value)
                this.inputType = inputType
            }
        val action =
            item.findViewById<ImageButton>(R.id.imagebutton_right).apply {
                if (copyLabel == null) {
                    visibility = View.GONE
                } else {
                    // Naming the field matters here: several of these buttons sit one under another.
                    contentDescription = activity.getString(R.string.copy_named_value, activity.getString(labelResId))
                    setOnClickListener { actions.copy(input.text.toString(), copyLabel) }
                }
            }
        container.addView(item)
        // The card opens read-only, and the initial state goes through the same setter the pencil uses.
        // Disabling only the EditText left the box around it looking editable, which only showed once the
        // outline started following the enabled state.
        return EditorField(inputLayout, input, action).also { it.setEditable(false) }
    }

    private fun configureEditing(
        view: View,
        entry: Entry,
        fields: List<EditorField>,
        customFields: CustomFieldsSection,
        onEditingChanged: (Boolean) -> Unit,
        selectedFolderId: () -> String,
    ) {
        val button = view.findViewById<ImageButton>(R.id.imageButtonPencil)
        button.contentDescription = activity.getString(R.string.edit_password)

        if (!entry.value.editable) {
            button.setColorFilter(color(R.color.password_status_insecure))
            button.setOnClickListener {
                uiMessageManager.show(R.string.this_password_is_not_editable, UiMessageDuration.LONG)
            }
            return
        }

        val (label, username, secret, url, notes) = fields
        var editing = false
        button.setColorFilter(color(R.color.password_status_secure))
        button.setOnClickListener {
            editing = !editing
            onEditingChanged(editing)
            fields.forEach { it.setEditable(editing) }
            customFields.setEditing(editing)
            secret.action.apply {
                setImageResource(if (editing) R.drawable.icon_autorenew_24 else R.drawable.icon_copy_24)
                contentDescription =
                    activity.getString(if (editing) R.string.generate_password else R.string.copy_value)
                setOnClickListener {
                    if (editing) secret.input.setText(PasswordGenerator.generate(actions.settings))
                    else actions.copy(secret.input.text.toString(), "password")
                }
            }
            button.setImageResource(if (editing) R.drawable.icon_save_24 else R.drawable.icon_edit_24)

            if (!editing) {
                actions.update(
                    entry.change {
                        it.copy(
                            label = label.input.text.toString(),
                            username = username.input.text.toString(),
                            password = secret.input.text.toString(),
                            url = PasswordUrls.normalize(url.input.text.toString()),
                            notes = notes.input.text.toString(),
                            customFields = customFields.serialized(),
                            folder = selectedFolderId(),
                        )
                    }
                )
            }
        }
    }

    private fun configureStatus(view: View, password: Password) {
        val status = PasswordStatus.from(password.status)
        view.findViewById<ImageButton>(R.id.imageButtonShield).apply {
            contentDescription = activity.getString(R.string.security_status)
            // An entry that has not reached the server has no rating to show a shield for. It gets an icon of
            // its own, so "not uploaded yet" never reads as a verdict on the password.
            if (status == PasswordStatus.PENDING) setImageResource(R.drawable.icon_cloud_upload_24)
            setColorFilter(color(status.colorResId))
            val explanation = PasswordStatus.explanationFor(password.status, password.statusCode)
            setOnClickListener { uiMessageManager.show(explanation, UiMessageDuration.LONG) }
        }
        // Said once on opening as well: the icon alone would be easy to miss.
        if (status == PasswordStatus.PENDING) uiMessageManager.show(status.explanationResId, UiMessageDuration.LONG)
    }

    private fun configureFavorite(view: View, entry: Entry) {
        view.findViewById<ImageButton>(R.id.imageButtonStar).apply {
            contentDescription = activity.getString(R.string.toggle_favorite)
            setColorFilter(color(R.color.favorite_star))
            var favorite = entry.value.favorite
            val render = {
                setImageResource(if (favorite) R.drawable.icon_star_filled_24 else R.drawable.icon_star_outline_24)
            }
            render()
            setOnClickListener {
                favorite = !favorite
                render()
                actions.update(entry.change { it.copy(favorite = favorite) })
            }
        }
    }

    private fun configureDelete(view: View, dialog: BottomSheetDialog, password: Password) {
        view.findViewById<ImageButton>(R.id.imageButtonTrashcan).apply {
            contentDescription = activity.getString(R.string.delete_password)
            setOnClickListener {
                AppDialog(activity)
                    .message(R.string.are_you_sure)
                    .button(R.string.cancel)
                    .button(R.string.yes, destructive = true) {
                        dialog.dismissIfAttached()
                        actions.delete(password)
                    }
                    .showCompact()
            }
        }
    }

    private fun color(resId: Int) = ContextCompat.getColor(activity, resId)

    /** The entry a card is showing, kept up to date with what the card itself has changed. */
    private class Entry(var value: Password) {
        /** Shows these tags in the card's tag box, where the card has one. */
        var showTags: ((List<String>) -> Unit)? = null

        fun change(change: (Password) -> Password): Password = change(value).also { value = it }
    }

    data class EditorField(val layout: TextInputLayout, val input: EditText, val action: ImageButton) {
        fun setEditable(editable: Boolean) {
            input.isEnabled = editable
            layout.isEnabled = editable
            // Disabling the box disables the icon inside it too, and the eye has to work on a read-only card:
            // that is when a password is looked up.
            endIcon()?.isEnabled = true
        }

        fun endIcon(): View? = layout.findViewById(com.google.android.material.R.id.text_input_end_icon)
    }

    private companion object {
        const val NOTES_MIN_LINES = 3
        const val DATES_TEXT_SIZE = 12f
        const val MILLIS_PER_SECOND = 1000L
    }
}

private operator fun <T> List<T>.component4(): T = this[3]

private operator fun <T> List<T>.component5(): T = this[4]

private const val PASSKEY_ROW_LINES = 5
