package com.dominikdomotor.nextcloudpasswords.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** One custom field of a password: a name the user chose, what kind of value it holds, and the value. */
data class CustomField(val label: String, val type: String, val value: String) {
    /** Whether the app shows and edits this field. The others are another client's and are only carried along. */
    val isVisible: Boolean
        get() = type in CustomFields.EDITABLE_TYPES
}

/**
 * The custom fields of a password, which the server keeps as one string of JSON.
 *
 * The string is a list of `{label, type, value}`. The server does not look inside it - on an encrypted account it
 * cannot - so the limits its documentation gives are for the client to keep: [MAX_FIELDS] fields, [MAX_LABEL]
 * characters in a name and [MAX_VALUE] in a value.
 *
 * Two types are not the app's to touch. `file` points into the user's Nextcloud files and `data` is storage for
 * other clients, one of which keeps its one-time-code secrets there. Both are kept exactly as they came and in
 * their place in the list, so that editing a password here never costs another client what it stored.
 */
object CustomFields {
    const val TYPE_TEXT = "text"
    const val TYPE_SECRET = "secret"
    const val TYPE_EMAIL = "email"
    const val TYPE_URL = "url"

    val EDITABLE_TYPES = listOf(TYPE_TEXT, TYPE_SECRET, TYPE_EMAIL, TYPE_URL)

    const val MAX_FIELDS = 20
    const val MAX_LABEL = 48
    const val MAX_VALUE = 320

    /**
     * The fields in [raw], or null when it is not something this app understands.
     *
     * Null matters: a string that cannot be read must not be offered for editing, because saving would replace it
     * with whatever was understood, which is nothing. No fields at all is written as an empty string by some
     * clients and as an empty list by others.
     */
    fun parse(raw: String): List<CustomField>? {
        if (raw.isBlank()) return emptyList()
        val json = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return null
        return when {
            json.isJsonNull -> emptyList()
            json.isJsonArray -> json.asJsonArray.map { field(it, null) ?: return null }
            // The shape of the first API version: an object with the name as the key.
            json.isJsonObject -> json.asJsonObject.entrySet().map { (label, value) -> field(value, label) ?: return null }
            else -> null
        }
    }

    private fun field(json: JsonElement, labelFromKey: String?): CustomField? {
        if (!json.isJsonObject) return null
        val entry = json.asJsonObject
        val label = labelFromKey ?: entry.string("label") ?: return null
        return CustomField(label, entry.string("type") ?: TYPE_TEXT, entry.string("value") ?: "")
    }

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString

    fun serialize(fields: List<CustomField>): String =
        JsonArray()
            .apply {
                fields.forEach { field ->
                    add(
                        JsonObject().apply {
                            addProperty("label", field.label)
                            addProperty("type", field.type)
                            addProperty("value", field.value)
                        }
                    )
                }
            }
            .toString()

    /**
     * [original] with its visible fields replaced by [edited], in the order they were edited in.
     *
     * The fields the app does not show stay where they were: each keeps its position relative to the visible
     * fields before it, and visible fields added since go to the end.
     */
    fun merge(original: List<CustomField>, edited: List<CustomField>): List<CustomField> {
        val remaining = edited.toMutableList()
        val merged = mutableListOf<CustomField>()
        original.forEach { field ->
            if (!field.isVisible) merged += field else remaining.removeFirstOrNull()?.let(merged::add)
        }
        return merged + remaining
    }
}
