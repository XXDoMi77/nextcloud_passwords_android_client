package com.dominikdomotor.nextcloudpasswords.dataclasses

/**
 * A way of looking at the password list: all of it, or the part that has something in common.
 *
 * Stored by name in the settings, so a constant is never renamed; a new one goes wherever it should appear in the row.
 */
enum class PasswordView {
    ALL,
    FAVORITES,
    SHARED_WITH_ME,
    SHARED_BY_ME,
    WEAK,
    TAGS,
    PASSKEYS,
    TRASH,
}
