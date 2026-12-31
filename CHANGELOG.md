# Changelog

Notable changes per release. Versions follow [semantic versioning](https://semver.org); a
pre-release tag means the line is still settling and belongs on a testing track.

## 1.4.0

### Added

- **Settings shared between devices.** The app's settings are kept on your Nextcloud as well, so a new
  installation and your other devices use the same ones. A device that already has settings of its own
  asks which set to keep and shows each setting that differs with both values. The login, the app
  lock and the encryption passphrase never leave the device. Can be switched off under Data & account.
- **Remembered autofill choices are shared too.** The entry you picked by hand for a site or an app is
  offered first on your other devices as well, and a site you tell the app to forget is forgotten on all
  of them. On an account with end-to-end encryption the list is encrypted with the account's key before
  it leaves the device. It follows the same switch as the settings.
- **The app's version** is at the bottom of the settings.
- **Reset settings** puts every setting back to its default in one step.
- **Tags can be made and changed in the app.** Where a password's tags are chosen, "New tag" makes one
  with a name and a colour, and the pencil beside a tag renames, recolours or deletes it.
- **A switch for the Passkey tag** under Data & account. Turning it off takes the tag off every entry
  and deletes it; turning it on puts it back. Either way the app asks first.

### Changed

- **Autofill always offers "Create login".** It used to appear only when no saved password matched, so
  a second account for a site could not be made from the form. It now sits below the matches and the
  search.
- **An autofill suggestion whose site icon is not on the device yet shows a letter icon,** the same one
  the Passwords server draws. Its "fill both" row used to show a key and looked like the password-only
  row below it.
- **The back gesture shows what it will do** before you let go. A password's card slides down with
  the gesture instead of shrinking, and the card for a new or edited password now moves as well.
  Dialogs draw back a little, and back from Folders or Settings starts the slide to the password list.
- **Dialogs follow Material's layout**: title, content and buttons share one 24dp inset. The Theme,
  Language and password-views dialogs no longer set their content a second step in from the title.
- **Clearer wording** for a few settings and messages, such as "Open details at full height" in place
  of "Expand bottom sheet", and some German grammar slips.

### Fixed

- **A slow start could show the sign-in screen to someone who was signed in.** The app decided before
  it had finished reading its stored data. Starting it again helped; now it waits.
- **Uninstalled apps in the remembered choices** are listed by their package name without the
  internal "app:" prefix.

## 1.3.0

### Added

- **Counts.** A line above the password list says how many passwords there are, or how many of
  them a view or a search has narrowed the list to. Each view's chip carries its number, the
  folder screen says what the open folder holds, and the settings give the totals for the account.
  "Show counts" in the settings turns the line and the chip numbers off.
- **A "Passkey" tag.** Every password that carries a passkey gets the tag "Passkey", and loses it
  when the passkey is deleted. The passkey itself is in a field other clients do not show, so the
  tag is how the Nextcloud web interface and other apps can list these passwords. The tag is made
  the first time it is needed; passkeys saved earlier are tagged with the next sync.
- **Language.** The app's language can be chosen in the settings, apart from the phone's: English,
  German, or following the system as before. On Android 13 and later it is the same choice the
  system's own per-app language setting shows.

### Changed

- A folder's number of passwords now includes those in the folders inside it.
- A password's details show when it was created and last changed with the time, to the second,
  not only the day.
- Saving a passkey no longer makes the website wait for the Nextcloud server. The passkey is kept
  on the device first, the website gets its answer at once, and the upload follows in the
  background; until it is through, the passkey's details say it is waiting. A card then
  confirms that the passkey was saved and shows the entry it is on; it closes by itself after
  ten seconds.
- A passkey's details say when it was made and when it first signed in.

### Fixed

- A search in the password list no longer stays applied with its search field gone. After the app
  had been in the background for a while, the list could come back still narrowed to the last
  search, or empty, with no field to show or clear it. The field now comes back with its text.
- A passkey that a website never took in, because saving it failed on the website's side, no
  longer piles up beside the one that works. Asking for a new passkey for that account offers the
  entry with the dead one first, and choosing it replaces it. And since only a working passkey
  ever signs in, "not used to sign in yet" marks the one that can go.

## 1.2.0

### Added

- **Custom fields.** A password's custom fields are shown under its notes: text, email addresses
  and links as they are, secrets masked behind an eye. While editing, values can be changed, a
  field removed, and a new one added with a name and a type; the create sheet offers the same.
  Fields other clients keep for themselves are left exactly as they were.
- **Tags on a password.** A password shows its tags, and tapping them opens a list of the
  account's tags to tick, each with its colour. The create sheet has the same field. Tags are
  still made and renamed in the web interface.
- A new password can be made a favourite straight away, with a star beside its name on the
  create sheet.
- A password's details say when it was created and last changed.
- **Passkeys, as a trial.** On Android 14 and later the app can be chosen as the place a
  website's passkey is saved, and signs you in with it afterwards. A passkey is kept on the
  password entry for its site, in a hidden field, so it is encrypted, synced and shared with
  that entry. A list asks which entry it belongs to: the site's entries first, a search through
  all the others, and a new entry as the last choice. Before a passkey is made or used the app
  lock is asked for, or the phone's own lock where no app lock is set. A "Passkeys" view lists
  the entries that carry one, and an entry's details show its passkey, with a button to delete
  it. Only websites in a known browser are served for now, not apps.
- **Updating a password from autofill.** "Save" in the system's prompt no longer always makes a
  new entry. A list asks whether the login is a change to an entry there already is: the
  entries for that site or app, a search through all the others, or a new entry. The chosen
  entry then opens as it would be after the change, with the changed fields marked and what
  they held before, to be saved or closed. An entry found through the search also gets the
  site's address, so it is offered there next time.

### Changed

- The shield on a password's details now says why the server rated it down: used for another
  entry as well, not changed for a long time, or on a list of leaked passwords.
- **Colour picker.** The three sliders of the accent colour picker have thicker, rounded tracks that
  show the colours they lead to, and a round thumb filled with the colour it is on.
- Dialogs on a tablet are no longer stretched across the whole screen.
- The reset button of a dialog sits beside its title, so it no longer takes room from the buttons
  below. A dialog's scrollbar is drawn beside the content, not over it.
- The two word lists under "Words for field detection" are as tall as their words, so the dialog
  scrolls as a whole and the lists no longer scroll inside it.

### Fixed

- A star given on a password's details was taken back by an edit saved on the same card
  afterwards. Each change now builds on the one before it.
- **Dialog buttons on narrow screens.** Where the buttons of a dialog did not fit side by side, on a
  small phone, with a large font or in German, the last one was squeezed until its label ran down
  the screen one letter per line. The buttons are now placed one under the other in that case.
- **Dialogs taller than the screen.** The options of "Views of the password list" and of other
  dialogs could run past the bottom edge with no way to reach them. They now scroll, and dialogs
  use more of the height on a short screen.

## 1.1.0

### Added

- **Hidden passwords.** A password's details now open with the password masked, and the same eye as
  on the create sheet reveals it, so opening an entry next to someone gives nothing away. A new
  "Hide passwords" switch under Security sets whether they start hidden (the default) or shown.
- **Passwords created offline are kept.** A password created without a connection used to be lost
  with an error. It is now stored encrypted on the device and uploaded with the next sync. Until
  then it is in the list and in autofill like any other entry, marked with a purple key, and its
  details show a cloud icon in place of the security shield.
- **Saving from autofill.** "Save" in the system's prompt after signing in somewhere did nothing.
  It now opens the create sheet over the app you were in, filled with what was captured, so you can
  check and correct it before it is stored. The prompt is only offered for forms with a password.
- **A note for Edge.** Edge sometimes shows no suggestions until it has been left and reopened.
  The autofill settings now say so, and what to do, when Edge is installed.
- **Related addresses.** An entry saved for www.example.com is now also offered on
  accounts.example.com and other addresses of the same site. Sites on shared hosts such as github.io
  are kept apart. A new "Match related addresses" switch under Autofill turns it off.
- **App lock.** The app can ask for a PIN or a password each time it is opened, set under Security in the
  settings. Fingerprint or face unlock can be switched on as well. The app locks again when you leave
  it, and is kept out of the recent-apps preview while a lock is set. Autofill asks for the lock too
  before a suggestion fills, and then not again for a minute, so a sign-in over two pages asks once.
- **Search in the settings.** A search button at the top of the settings opens a search that finds a
  setting by its name, its description or a related word, such as "fingerprint" or "dark". The settings
  found can be changed right there.
- **Swipe between tabs.** Dragging sideways moves between Folders, Passwords and Settings, with the
  tabs following the finger.
- **Views of the password list.** A row of chips shows only favourites, passwords shared with you,
  passwords you shared, or weak ones. The settings choose which views are offered, whether the list
  opens on a fixed view or the one used last, and whether the row sits at the bottom or the top.
- **Floating search button.** The password list is searched from a button above the add button,
  within reach of the thumb, and no longer has a title bar. A switch in the settings puts the search
  back in a title bar.
- **Support the app.** A row at the end of the settings opens a donation page in the browser. It is
  optional and unlocks nothing; coming back from a completed donation says thank you.
- **Tags and Trash.** Two more views of the password list. Tags shows the tagged passwords and narrows
  them to one tag; Trash shows what was deleted, to restore it or delete it for good.

- **Address help.** The address field of a password starts with `https://` when tapped, and an address typed
  without it gets it added. A login saved from an app is stored with that app as its address
  (`androidapp://` and the package), so autofill offers it first in that app, and its open button starts the app.

- **Create a login from the autofill popup.** Where no entry matches, the suggestions offer "Create login":
  the create sheet opens with the site, its address, the username typed so far and a generated password,
  and saving it stores the entry and fills the form. Made for signing up somewhere new.

### Changed

- A login captured by autofill is no longer lost when its review sheet cannot open, which happens
  when the app you signed in to closes its window at that moment. The next time you open the app
  it asks whether to review and save the login or discard it.
- The URL saved from autofill keeps the page's own scheme where the browser reports it.
- Opening a folder and going back up now slide the list sideways in the direction of travel, like
  the tabs. The autofill inspector does the same, and the search field fades in and out.
- The "Autofill in Chrome" and "Autofill in Edge" rows in the settings carry an info icon, since they
  explain something rather than open a feature.
- "Expand bottom sheet" now applies to a password's details as well as to the create sheet.
  The details used to open fully expanded whatever the setting said.
- Favicon downloads learn the server's rate limit from its answers and slow down at the first
  rejection, instead of pacing against a guessed rate.
- A lone sign-in field named "account", as on Apple's sign-in page in Edge, is recognised as a
  username. The word is added once to existing word lists as well.

- The key in the app icon and in the app itself has been redrawn with cleaner lines.

- One back gesture closes an empty search on the password list together with its keyboard. It used
  to take two: one for the keyboard, one for the search.

- The marker under the selected tab in the bottom bar moves along with the finger while dragging
  between tabs, stretching like a droplet on the way, and slides over on a tap. Icons and labels fade
  from one tab to the next along with it.

### Fixed

- The autofill popup was unreadable on Samsung devices in dark mode: One UI draws the popup white
  while the rows used light text. Each row now paints its own background, and takes it and its text
  colours from the app's palette, so the popup matches the theme you chose.
- A Nextcloud on your own network whose self-signed certificate was issued for another name, as
  happens when you reach it by IP address, was refused with "doesn't seem to point to a Nextcloud
  server". The certificate prompt now appears for it too, and says that the name differs.
- A password shared with someone could take minutes to reach them, or much longer on a server
  without a system cron. The app now asks the server to process shares right after sharing and at
  the start of every sync, the way the web interface does. A share the server has not carried across
  yet is marked as waiting.
- After signing in through a link that carries the login back to the app, the password list stayed
  empty until the app was left and reopened. The first sync now starts as soon as the login is saved.
- Signing out and straight into another account could also leave the list empty, because the new
  account's first sync waited behind the old account's favicon downloads.
- After signing out, favicon downloads that were still running kept asking the server with the
  revoked login. A Nextcloud counts those as failed logins and can lock the device's address out for
  a while. They now stop as soon as the account changes.
- Clearing the offline storage while a sync was finishing could leave the list empty until the tab
  was pressed again. Going back to the list now waits for that sync and fetches again if needed.
- The app could crash when the screen was restarted while a password was being saved, deleted or
  shared, for example by rotating the device at that moment.
- Signing out while a sync was still running could put that account's passwords back on the device
  after they had been wiped. What a sync brings is now only kept while signed in.
- The accent colour did not reach every part of the app in dark mode, and with a muted colour some
  buttons and filled areas all but vanished in light mode. Every mode now takes the generated palette,
  filled areas keep a visible contrast to what is behind them, and switching between dark and pure
  black applies at once.
- Favicons arriving during a sync left half-faded copies of rows on the list, and a row could stay
  on its placeholder icon until something else redrew it.
- The app could crash on the folders tab when the theme was changed, even while another tab was showing.
- Autofill found no username on pages that keep the password box collapsed right under the address
  box, as Netflix does in Edge. The two boxes may now overlap slightly and still count as a pair.
- An entry was offered on a site whose address merely appears inside the entry's label: on x.com,
  entries labelled dropbox.com or netflix.com showed up. The label has to name the site itself.
- Saving from autofill no longer stores a login the app already holds, or a password a browser
  reported only as dots.
- A change made while a sync was running could be undone by that sync until the next one: a star
  gone again, or a deleted password back in the list.
- On an account with end-to-end encryption, a passphrase the server no longer accepts is forgotten at
  once. It used to be offered again on every sync, and after a few wrong answers the server signs the
  app out.
- On an account with end-to-end encryption, a shared password can be edited. The app tried to
  encrypt it, which the server refuses.
- Deleting a password that another device had already moved to the trash no longer deletes it for good.
- Editing or deleting a shared password reaches the people it is shared with right away, not minutes later.
- Changing a share no longer removes an expiry date set on the web, and renaming or moving a folder
  no longer removes its favourite mark.
- On an account with end-to-end encryption, the first sync after ten idle minutes no longer fails
  with "session expired".
- An entry without a web address no longer sends its name unencoded when its icon is fetched, and
  an entry encrypted end to end does not send its name at all.

## 1.0.1

A round of autofill work, most of it prompted by fill requests that named the wrong field or none at
all.

### Added

- **Form level field detection.** Fields are now judged against the rest of the form rather than one
  view at a time, and a username and password box are paired by where they sit on screen when
  nothing else identifies them. Independently written, but the approach is owed to Keepass2Android.
- **Three ways to use a suggestion.** Every entry offers filling both fields, only the username, or
  only the password, so a box this app read wrongly can still be filled correctly. Each row wears the
  entry's favicon with a small person or key badge, the same pair the password list uses.
- **Remembered choices.** Picking an entry from "Search all passwords" files it against that site or
  app, together with what you typed to find it: the entry is offered first next time, ahead of every
  guess, and the picker opens with the same search. A new settings screen lists everything this has
  happened for and clears any of it.
- **A Chrome walkthrough.** Chrome 121 and later ignore a third party autofill service until the user
  turns it on in Chrome's own settings, silently. Settings now says so, with the steps, and stops
  offering the walkthrough once Chrome has actually asked.

### Changed

- Suggestion rows identify themselves by username rather than by naming their action, so two accounts
  on one site can be told apart. What each row does moved to its badge and to the text a screen
  reader announces.
- The picker no longer decodes every stored favicon when it opens; it decodes the rows it shows, off
  the main thread.
- A dialog's body now starts where its title starts.

### Fixed

- Passwords shared with you were listed as shared by you.
- The share list was cut off in the password detail sheet.
- The single field rows appeared on one field and were silently missing from every other one.
- Deprecated status and navigation bar colour calls that Android 15 warns about.

## 1.0.0

The first version under semantic versioning. It follows the "Preview 10" series, and carries a large
architecture and interface rebuild.

### Upgrading

Updating from Preview 10 signs you out once. The stored document now carries the layout it was
written with, and anything written before that tag is cleared rather than reinterpreted - the shapes
happen to line up this time, but only by luck, and checking that by hand every release is the kind of
task that is fine until the once it is not. Nothing is deleted from your Nextcloud; sign in again and
everything syncs back. The app explains this on the login screen rather than just appearing signed
out.

### Added

- **Material 3 theming from a single seed colour.** Every colour in the app is generated from one
  seed: the colour the Nextcloud admin set in the Theming app, a colour picked by hand, or the
  system wallpaper. Fetched from `ocs/v2.php/cloud/capabilities` on each sync.
- **Light, dark and AMOLED modes.** AMOLED forces dark and takes the window to true black while
  keeping the container tones above it, so cards and sheets still read as separate objects.
- **A colour picker** with hue, saturation and brightness sliders, a hex field, and a reset that goes
  back to whatever the server says.
- **Neutral body text by default**, with a setting to let text carry the seed's hue as well.
- Password creation now disables the form while saving, closes on success, and scrolls to the new
  entry and briefly highlights it.
- Clearing the offline storage asks for confirmation and explains what it does; returning to an
  empty password list then fetches automatically.
- A progress bar during any sync that has nothing cached to show — a first login, or after the
  offline copy has been cleared.
- Editable word lists for autofill field detection, and a custom look-alike character list for the
  password generator, both resettable.
- Clipboard clearing is now configurable: how long a copied password stays, and whether it is
  taken back at all. Clearing is safer, but it also removes something the user asked for, so the
  trade is theirs.

### Changed

- The release build is optimised and shrunk with R8, which takes the download from 15.5 MB to 5.6 MB.
  It had been disabled after an earlier attempt crashed; the cause turned out to be a stripped type
  attribute rather than anything fundamental.

- Every dialog is one shared implementation with a consistent size, button row and destructive
  colour, replacing `AlertDialog`.
- The app draws edge to edge, and the system bar icons follow the colour actually behind each bar.
- Settings rows toggle from anywhere along the row, not only from the switch.
- Defaults for new installs: inline keyboard suggestions off, expanded bottom sheet on, screenshots
  allowed. Existing installs keep whatever was chosen.
- The offline store and its favicon cache are excluded from backup and device-to-device transfer,
  because the key that decrypts them never leaves the device.

### Security

- An `nc://login/...` callback carrying credentials is now only acted on when it answers a login this
  app started, against the server the user entered. The scheme is a custom one with nothing proving
  who may use it, so previously a link on any page could have pointed the app at another Nextcloud:
  the password list would have been replaced by that server's on the next sync, autofill would have
  offered its entries, and anything created afterwards would have been created there. Nothing was
  ever uploaded to such a server - syncing only reads - and no release carried this.

### Fixed

- A crash when certain search terms were typed, caused by stale layout positions being used to order
  favicon decoding.
- Search results now scroll back to the top so the best match is visible.
- Text on filled containers was at the WCAG minimum and looked washed out; it is now 13:1 in light
  and 8.9:1 in dark, asserted across every seed.
- The fast scrollbar ignored the chosen colour.
- The server's colour is applied on the first sync after login instead of on the next start.
- The server-URL screen reports problems as toasts rather than through an unreadable popup.
- A request that cannot reach the server now says so, instead of "something went wrong". Every
  failing action shares one reporting path, so this covers creating, editing, sharing, folders and
  syncing alike.
