package com.dominikdomotor.nextcloudpasswords.dataclasses.tags

import com.google.gson.annotations.SerializedName

/** A label the user hangs on passwords, as the server lists it. Label and colour are encrypted on an E2E account. */
data class Tag(
    @SerializedName("id") val id: String = "",
    @SerializedName("label") val label: String = "",
    @SerializedName("color") val color: String = "",
    @SerializedName("cseKey") val cseKey: String = "",
    @SerializedName("cseType") val cseType: String = "none",
    @SerializedName("revision") val revision: String = "",
    @SerializedName("hidden") val hidden: Boolean = false,
    @SerializedName("favorite") val favorite: Boolean = false,
    @SerializedName("trashed") val trashed: Boolean = false,
)
