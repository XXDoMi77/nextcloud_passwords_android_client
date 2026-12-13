package com.dominikdomotor.nextcloudpasswords.dataclasses

/** What the app lock asks for. The two differ in the keyboard they bring up and in nothing else. */
enum class AppLockKind {
    NONE,

    /** Digits only, typed on a number pad. */
    PIN,

    /** Any characters, typed on the full keyboard. */
    PASSWORD,
}
