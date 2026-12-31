package com.dominikdomotor.nextcloudpasswords.managers

/** File names used by [EncryptedFileManager]. */
object Keys {
    const val NOT_FOUND: String = "not_found"
    const val LOG_TAG: String = "Nextcloud Passwords"
    const val DATA: String = "data"
    /**
     * Per-favicon cache directory.
     *
     * Deliberately not "favicons": that name is taken by the pre-Preview-10 single-blob cache, and a directory cannot
     * be created where a regular file already exists (ENOTDIR).
     */
    const val FAVICON_DIRECTORY: String = "favicon_cache"

    /** The single-blob favicon cache this replaced; read once, then deleted. */
    const val LEGACY_FAVICON_BLOB: String = "favicons"

    /** The entry the user picked by hand for each site or app, kept out of [DATA] so the two cannot clobber. */
    const val AUTOFILL_LINKS: String = "autofill_links"

    /** The same for the account's other devices, and the sites to forget; written by the app, not by autofill. */
    const val AUTOFILL_LINKS_SHARED: String = "autofill_links_shared"

    /** One file per password that was created here and has not reached the server yet. */
    const val PENDING_PASSWORDS_DIRECTORY: String = "pending_passwords"

    /** One file per passkey that is waiting to be put on its entry on the server. */
    const val PENDING_PASSKEYS_DIRECTORY: String = "pending_passkeys"

    /** One file per passkey kept on this device. */
    const val PASSKEYS_DIRECTORY: String = "passkeys"

    /** What the autofill service captured from a form, waiting for the save screen to pick it up. */
    const val AUTOFILL_SAVE_DRAFT: String = "autofill_save_draft"
}
