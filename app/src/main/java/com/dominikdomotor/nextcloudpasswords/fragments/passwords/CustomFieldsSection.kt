package com.dominikdomotor.nextcloudpasswords.fragments.passwords

import android.app.Activity
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.data.CustomField
import com.dominikdomotor.nextcloudpasswords.data.CustomFields
import com.dominikdomotor.nextcloudpasswords.fragments.settings.AppearanceDialog
import com.dominikdomotor.nextcloudpasswords.ui.AppDialog
import com.google.android.material.textfield.TextInputLayout

/**
 * The custom fields of a password, as rows under its own fields.
 *
 * Shared by the details sheet and the create sheet, which differ only in that a new password has nothing to copy
 * yet. Read-only, each row is the value with a copy button, a secret behind the same eye the password has. While
 * editing, the values can be changed, the button beside each row removes it, and a button under the rows adds one.
 *
 * A field's name and type are chosen when it is added and not changed afterwards. Fields of a type the app does
 * not show are not rows here; [serialized] puts them back where they were.
 *
 * @param raw the fields as the password carries them
 * @param copy copies a value under a label, or null where there is nothing worth copying yet
 * @param hideSecrets whether a secret starts out masked
 */
class CustomFieldsSection(
    private val activity: Activity,
    container: LinearLayout,
    private val raw: String,
    private val copy: ((value: String, label: String) -> Unit)?,
    private val hideSecrets: Boolean,
) {
    /** Null when [raw] could not be read; then nothing is shown and [serialized] hands [raw] back untouched. */
    private val original: List<CustomField>? = CustomFields.parse(raw)
    private val inflater: LayoutInflater = activity.layoutInflater
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val addButton: View = inflater.inflate(R.layout.custom_field_add_button, container, false)
    private val shown = mutableListOf<Row>()
    private var editing = false

    init {
        container.addView(rows)
        container.addView(addButton)
        addButton.setOnClickListener { askForNewField() }
        original?.forEachIndexed { index, field -> if (field.isVisible) addRow(field, index) }
        setEditing(false)
    }

    /** Whether anything is in the rows, for a sheet deciding if closing would throw work away. */
    val hasFields: Boolean
        get() = shown.isNotEmpty()

    fun setEditing(editing: Boolean) {
        this.editing = editing
        addButton.visibility = if (editing && original != null) View.VISIBLE else View.GONE
        shown.forEach(::render)
    }

    /** The fields as they now stand, in the form the password carries them. */
    fun serialized(): String {
        val before = original ?: return raw
        val (old, new) = shown.partition { it.origin != null }
        val merged = CustomFields.merge(before, old.associate { it.origin!! to it.current() }, new.map { it.current() })
        // A password that had no fields and still has none keeps saying so the way it did.
        return if (merged.isEmpty() && before.isEmpty()) raw else CustomFields.serialize(merged)
    }

    /** @param origin where the field sits among the fields the password came with, or null for one added here */
    private fun addRow(field: CustomField, origin: Int? = null) {
        val item = inflater.inflate(R.layout.password_edit_bottom_sheet_dialog_property_item, rows, false)
        val layout = item.findViewById<TextInputLayout>(R.id.property_input_layout)
        val input = item.findViewById<EditText>(R.id.edittext_middle_left)
        layout.hint = field.label
        input.inputType = inputTypeFor(field.type)
        input.filters = arrayOf(InputFilter.LengthFilter(CustomFields.MAX_VALUE))
        input.setText(field.value)
        val row =
            Row(field, origin, item, PasswordDetailsController.EditorField(layout, input, item.findViewById(R.id.imagebutton_right)))
        if (field.type == CustomFields.TYPE_SECRET) {
            layout.endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            if (!hideSecrets) row.editor.endIcon()?.performClick()
        }
        shown += row
        rows.addView(item)
        render(row)
    }

    private fun render(row: Row) {
        row.editor.setEditable(editing)
        row.action.apply {
            when {
                editing -> {
                    visibility = View.VISIBLE
                    setImageResource(R.drawable.icon_delete_24)
                    contentDescription = activity.getString(R.string.custom_field_remove, row.field.label)
                    setOnClickListener {
                        shown -= row
                        rows.removeView(row.item)
                        addButton.isEnabled = true
                    }
                }
                copy != null -> {
                    visibility = View.VISIBLE
                    setImageResource(R.drawable.icon_copy_24)
                    contentDescription = activity.getString(R.string.copy_named_value, row.field.label)
                    setOnClickListener { copy.invoke(row.input.text.toString(), row.field.label) }
                }
                else -> visibility = View.GONE
            }
        }
    }

    private fun askForNewField() {
        val hidden = original.orEmpty().count { !it.isVisible }
        if (shown.size + hidden >= CustomFields.MAX_FIELDS) {
            AppDialog(activity)
                .message(activity.getString(R.string.custom_field_limit, CustomFields.MAX_FIELDS))
                .button(R.string.close)
                .showCompact()
            return
        }
        val dialog = AppDialog(activity)
        val content = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_custom_field, null)
        val nameLayout = content.findViewById<TextInputLayout>(R.id.custom_field_name_layout)
        val name = content.findViewById<EditText>(R.id.custom_field_name)
        val types =
            AppearanceDialog.radioGroup(
                dialog.context,
                CustomFields.EDITABLE_TYPES.map { activity.getString(typeName(it)) },
                0,
            )
        content.findViewById<FrameLayout>(R.id.custom_field_types).addView(types)
        dialog
            .title(R.string.custom_field_add)
            .scrollingContent(content)
            .button(R.string.cancel)
            .button(R.string.custom_field_add_confirm, dismissOnClick = false) {
                val label = name.text.toString().trim()
                if (label.isEmpty()) {
                    nameLayout.error = activity.getString(R.string.custom_field_name_required)
                } else {
                    val type = CustomFields.EDITABLE_TYPES.getOrElse(types.checkedRadioButtonId) { CustomFields.TYPE_TEXT }
                    addRow(CustomField(label, type, ""))
                    dialog.dismiss()
                    shown.last().input.requestFocus()
                }
            }
            .showCompact()
        name.requestFocus()
    }

    private fun inputTypeFor(type: String): Int =
        when (type) {
            CustomFields.TYPE_SECRET ->
                InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            CustomFields.TYPE_EMAIL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            CustomFields.TYPE_URL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            else -> InputType.TYPE_CLASS_TEXT
        }

    private fun typeName(type: String): Int =
        when (type) {
            CustomFields.TYPE_SECRET -> R.string.custom_field_type_secret
            CustomFields.TYPE_EMAIL -> R.string.custom_field_type_email
            CustomFields.TYPE_URL -> R.string.custom_field_type_url
            else -> R.string.custom_field_type_text
        }

    private class Row(
        val field: CustomField,
        val origin: Int?,
        val item: View,
        val editor: PasswordDetailsController.EditorField,
    ) {
        /** The field with the value its row holds now. */
        fun current() = field.copy(value = input.text.toString())

        val input: EditText
            get() = editor.input

        val action: ImageButton
            get() = editor.action
    }
}
