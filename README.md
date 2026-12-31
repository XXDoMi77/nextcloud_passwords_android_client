# Nextcloud Passwords for Android

An open-source Android client for the [Nextcloud Passwords](https://apps.nextcloud.com/apps/passwords) application.

<a href='https://play.google.com/store/apps/details?id=com.dominikdomotor.nextcloudpasswords' target="_blank" rel="noopener noreferrer">
  <img alt='Get it on Google Play' src='https://play.google.com/intl/en_us/badges/images/badges/en_badge_web_generic.png' width='240px'/>
</a>


---


## About the Project

This project aims to be a fully-featured, secure, and user-friendly password manager for Android that
syncs with your self-hosted Nextcloud instance. It leverages the Android Autofill framework for seamless
integration with other apps and browsers.

The current version is on the [releases page](https://github.com/XXDoMi77/nextcloud_passwords_android_client/releases),
and [CHANGELOG.md](CHANGELOG.md) says what changed in each one. Feedback and contributions are always
welcome.

---

## Screenshots

<p float="left">
  <img alt="Password list" src="docs/screenshots/01.png" width="150" />
  <img alt="Autofill" src="docs/screenshots/02.png" width="150" />
  <img alt="Search" src="docs/screenshots/03.png" width="150" />
  <img alt="Creating a password" src="docs/screenshots/04.png" width="150" />
  <img alt="Password generation settings" src="docs/screenshots/05.png" width="150" />
  <img alt="Password details" src="docs/screenshots/06.png" width="150" />
  <img alt="Folders" src="docs/screenshots/07.png" width="150" />
  <img alt="Light and dark" src="docs/screenshots/08.png" width="150" />
</p>

---

## Features

### Current Features
- **Secure login & sync:** Nextcloud Login Flow v2, with a foreground service that survives the
  browser handover and returns you to the app automatically.
- **Full password management:** create, view, edit, delete, and mark favourites. A password opens
  masked until you tap the eye, unless you turn that off.
- **Custom fields:** text, secret, email and link fields are shown on a password and can be added,
  changed and removed; fields of other types are carried through an edit untouched.
- **Folders:** browse a folder tree with breadcrumbs, and create, rename, move and delete folders.
- **End-to-end encryption:** full `CSEv1r1` support: the `PWDv1r1` challenge, keychain decryption,
  and per-field encryption on write. The passphrase stays in memory unless you opt into storing it.
- **Sharing:** share with server-backed recipient search, adjust permissions, and revoke shares.
- **Android Autofill:** form-level field detection from the form's own hints or, failing those, from
  where the fields sit, inline (keyboard) suggestions, a searchable picker, a manual fallback for
  unrecognised fields, and a per-app blocklist. Every suggestion can fill both fields, only the
  username or only the password, so a field the app read wrongly can still be filled. An entry picked
  from the search is remembered for that site or app and offered first next time, on your other
  devices too. Chrome 121 and
  later ignore a third-party autofill service until it is enabled in Chrome's own settings, and the
  app's settings walk you through that. An entry saved for one address of a site is offered on its
  other addresses too (`www.example.com` on `accounts.example.com`), which a switch turns off.
- **Creating from autofill:** where no entry matches, the suggestion list offers "Create login". It opens
  the create sheet with the site, its address, the username typed so far and a generated password, and
  saving it fills the form.
- **Saving from autofill:** "Save" in the system's prompt after signing in somewhere asks whether
  the login is a change to an entry there already is or a new one, and opens it in the app's editor
  to check before it is stored, with the fields a change would alter marked.
- **Passkeys (trial):** on Android 14 and later the app can keep a website's passkey on the password
  entry for that site and sign in with it. The passkey is kept on the device first and uploaded in
  the background, so the website does not wait for the server, and a card confirms where it went.
  Entries that carry one get the tag "Passkey", which is how the web interface can list them.
- **Offline caching:** passwords and favicons are stored AES-256-GCM encrypted with a key held in
  the Android Keystore, and are readable without a connection. A password created offline is kept on
  the device, marked as waiting, and uploaded with the next sync.
- **App lock:** an optional PIN or password asked for whenever the app is opened, with fingerprint or
  face unlock on top if you want it. The app locks again when you leave it, stays out of the
  recent-apps preview while a lock is set, and autofill asks for the lock before a suggestion fills.
- **Password generation:** configurable length, symbol set and symbol count, with an option to
  exclude look-alike characters.
- **One-handed search:** the password list is searched from a floating button and has no title bar;
  a setting brings the title bar back.
- **Views:** a row of chips narrows the list to favourites, passwords shared with you or by you, weak
  ones, tagged ones or the trash; which views are offered, where the list starts and where the row sits
  are settings.
- **Tags and trash:** a password's tags are shown on it and chosen from a list, where tags can also be
  made, renamed, recoloured and deleted; the Tags view narrows to one tag, and the Trash view restores
  a deleted password or deletes it for good.
- **Settings on all your devices:** the app's settings and the remembered autofill choices are kept on
  your Nextcloud, so a new installation and your other devices use the same ones. The login, the app
  lock and the encryption passphrase stay on the device, and on an account with end-to-end encryption
  the remembered choices are encrypted with the account's key. A switch turns it off, and "Reset
  settings" puts everything back to its default.
- **Counts:** the password list, each view's chip and the folder screen say how many passwords they
  hold, a folder counting its subfolders too; a switch turns the numbers off.
- **Language:** English or German, chosen in the settings apart from the phone's language.
- **Swipe between tabs:** dragging sideways moves between Folders, Passwords and Settings.
- **Searchable settings:** a search button at the top of the settings finds a setting by its name,
  its description or a related word.
- **Theming:** the whole interface is a Material 3 palette generated from one seed colour: the colour
  your Nextcloud admin set in the Theming app, one you pick, or your wallpaper. Light, dark and an
  AMOLED mode with true-black surfaces. Status colours stay literal so they still read as signals.
- **Privacy:** the window opens with `FLAG_SECURE` set and only relaxes it if you allow screenshots,
  and copied secrets are marked sensitive and cleared from the clipboard after 30 seconds.
- **No backup by default:** the offline store is encrypted with a key that never leaves the device, so
  it is excluded from cloud backup and device-to-device transfer rather than restored unreadable.
- **Self-signed certificates:** pin and trust a certificate after showing you its SHA-256
  fingerprint and expiry, including one issued for another name than the address you typed, as is
  common for a server on your own network.

### Roadmap (Planned Features)
- Share expiry dates.
- Passwords API token and 2FA support (only the `PWDv1r1` challenge is implemented today).

---

## Architecture

- **Kotlin, views (no Compose), Material 3**, `minSdk 29` / `targetSdk 36`, Java 17.
- **Hilt** for dependency injection throughout.
- **`PasswordRepository`** is the single entry point for password data. It sequences "call the
  server, then update the local store" and returns a typed `ApiResult` for every operation, so
  failures carry a reason instead of being indistinguishable from an empty result.
- **`StorageManager`** owns the encrypted local document and publishes immutable `StateFlow`
  snapshots. Callers never receive the backing collections.
- **ViewModels** (`PasswordsViewModel`, `FoldersViewModel`, `SettingsViewModel`,
  `PasswordActionsViewModel`, `OverviewViewModel`) hold all screen state; fragments only render and
  forward events.
- **`PasswordsApiClient`** issues every API call in one place, so connection handling, session-token
  capture and status-code mapping are not repeated per endpoint.
- **`ui/theme/`** generates the Material 3 palette from a seed colour and delivers it by overriding the
  app's own colour resources at runtime, so the theme itself stays static and every `?attr/` reference
  follows the seed. `PaletteGenerator` is a pure function of the seed and is unit-tested as one,
  including its contrast guarantees.

## Documentation

- [CHANGELOG.md](CHANGELOG.md): what changed, per release.
- [docs/DESIGN_NOTES.md](docs/DESIGN_NOTES.md): decisions and traps that are expensive to rediscover:
  why the theme is static while the resource values move, why the dialog style has to be a
  `ThemeOverlay`, which colours must stay literal because they are inflated in another app's process.

---

## Building from Source

To build and run this project yourself, follow these simple steps:

1.  **Clone the repository:**
    ```bash
    git clone https://github.com/XXDoMi77/nextcloud_passwords_android_client.git
    ```
2.  **Open in Android Studio:**
    Open the cloned project directory in the latest stable version of Android Studio.
3.  **Sync Gradle:**
    Allow Android Studio to automatically download and sync the required Gradle dependencies.
4.  **Build & Run:**
    Build and run the app on an emulator or a physical Android device.

### Checks

```bash
./gradlew :app:ktfmtCheck        # formatting (ktfmt, kotlinlang style, 120 columns)
./gradlew :app:testDebugUnitTest # unit tests
./gradlew :app:lintDebug         # Android lint
```

`lintDebug` is stricter than it looks: `MissingTranslation` is fatal, so every user-visible string
needs its German twin in `values-de/strings.xml` before a release build will pass.

Formatting is enforced by the build, not only by the IDE. Run `./gradlew :app:ktfmtFormat` to fix.

### Device checks

The instrumented tests under `app/src/androidTest` drive the real app on an emulator without Espresso,
whose touch injection no longer works on Android 17. `ThemeTourTest` walks every screen and dialog in
light, dark and pure black for seven seed colours and draws a picture of each from inside the app, so
secure windows do not blank it; `tools/Capture-ThemeTour.ps1` runs it and lays the pictures out on one
contact sheet per mode. `DialogTourTest` opens every dialog and fails if a button label wraps or is cut,
or if content cannot be scrolled to; `tools/Capture-DialogTour.ps1` runs it on one emulator as a small
phone, a common one, a large one and a tablet, in English and German and with a large font, and
`tools/review_tour.py` steps through the pictures of either tour so the wrong ones can be marked.
`StoreScreenshotsTest` raises the screens behind the store and README set, and
leaves the actual capture to a host-side script, because those shots want the status bar and the
keyboard that an in-process drawing cannot show.

The feature tests under `features` use the app the way a person does, against a real Nextcloud, and
check the result on the server. They write to the account the app is signed in to, so they only run
when the runner argument `server` names that account's host, which should be a throwaway instance.
Each step leaves a picture in the app's cache directory. They are grouped by package (`settings`,
`passwords`, `sharing`, `account`, `autofill`, `navigation`), so one group can be run alone while
working on it:

```bash
adb shell am instrument -w -e server <test host> \
    -e package com.dominikdomotor.nextcloudpasswords.features.settings \
    com.dominikdomotor.nextcloudpasswords.test/androidx.test.runner.AndroidJUnitRunner
```

Naming the parent package `features` runs them all.

### Release builds

Release signing material is deliberately kept outside this repository, so a signed build cannot be
produced from a clean clone. The build script reads the keystore path from the
`NPAC_KEYSTORE_PROPERTIES` environment variable (or the `releaseKeystoreProperties` Gradle property)
and falls back to an unsigned release build when neither is set.

---

## Versioning

`versionName` is semantic, and carries a pre-release tag while a line is still settling:
`1.0.0-beta01`, then `1.0.0` once it is stable. A name with a pre-release tag belongs on a testing
track rather than production, and the release workflow marks such a tag as a GitHub pre-release so it
does not take over the "latest release" slot.

`versionCode` is the version written as one number: the major version, then the minor and the patch
with two digits each, so `1.1.0` is `10100` and `1.2.3` is `10203`. (Releases up to `1.0.1` counted
up from 1 instead.) Play only requires that it be larger than the last upload, and a code is spent
the moment Play sees it: deleting a release does not hand it back. A second upload of the same
version therefore needs the next patch number, and so does a pre-release that is to be followed by a
final build.

Pushing a `v*` tag builds and publishes the signed release. The APK attached there is signed with a
different key than the copy Google distributes, because Play re-signs with its own app signing key, so
the two cannot update over one another. Install from one source or the other, not both.

---

## Acknowledgements

Autofill field detection follows several approaches taken by
[Keepass2Android](https://github.com/PhilippC/keepass2android) (GPLv3, © Philipp Crocoll): trusting a form's own
autofill hints exclusively when it provides any, pairing an unlabelled field with the password next to it rather than
judging it alone, refusing to classify a single field unless the user has focused it, and excluding anything that
describes itself as a search box. Reading that project made the difference between guessing at these rules and knowing
which ones matter.

The implementation here is our own rather than a port: no Keepass2Android code is included, and this project remains
under the AGPLv3. The credit is due all the same.

---

## Disclaimer

This application is provided "as is" and without warranty of any kind. The author is not liable for any damages resulting from the use of this software. Please use it at your own risk.
